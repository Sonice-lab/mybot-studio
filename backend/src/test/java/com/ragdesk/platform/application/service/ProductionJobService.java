package com.ragdesk.platform.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.application.error.ApplicationErrorCode;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ProductionJobApplyConcurrencyTest {

    @Autowired
    private ProductionJobService productionJobService;

    @MockitoSpyBean
    private ChatbotService chatbotService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void 같은_워크스페이스의_동시_신청은_최초_작업을_한_건만_생성한다()
        throws Exception {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        WorkspaceFixture fixture = createWorkspace(transaction);
        LoginUser customer = new LoginUser(fixture.memberId(), Role.CLIENT);
        CyclicBarrier afterDuplicateCheck = new CyclicBarrier(2);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            doAnswer(invocation -> {
                awaitBothRequests(afterDuplicateCheck);
                return invocation.callRealMethod();
            }).when(chatbotService).createCandidateBot(fixture.workspaceId());

            Future<?> first = executor.submit(() -> apply(customer));
            Future<?> second = executor.submit(() -> apply(customer));

            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);

            Long jobCount = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM production_jobs job
                    JOIN support_rooms room ON room.id = job.room_id
                    WHERE room.workspace_id = ?
                      AND job.kind = 'INITIAL'
                      AND job.status NOT IN ('COMPLETED', 'CANCELED', 'REFUNDED')
                    """, Long.class, fixture.workspaceId());

            assertThat(jobCount)
                .as("같은 워크스페이스의 진행 중인 최초 제작 작업 수")
                .isEqualTo(1L);
        } finally {
            deleteFixture(transaction, fixture);
        }
    }

    private void apply(LoginUser customer) {
        try {
            productionJobService.apply(customer);
        } catch (BusinessException exception) {
            if (exception.errorCode() != ApplicationErrorCode.INITIAL_JOB_EXISTS) {
                throw exception;
            }
        }
    }

    private void awaitBothRequests(CyclicBarrier barrier) {
        try {
            barrier.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("동시 신청 실행이 중단됨", exception);
        } catch (BrokenBarrierException | TimeoutException exception) {
            throw new AssertionError("두 요청이 후보 챗봇 생성 단계에 도달하지 못함", exception);
        }
    }

    private WorkspaceFixture createWorkspace(TransactionTemplate transaction) {
        return transaction.execute(status -> {
            jdbcTemplate.update("""
                    INSERT INTO members (issuer, subject, email, role, status)
                    VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')
                    """,
                "https://accounts.google.com",
                UUID.randomUUID().toString(),
                "production-apply-concurrency@example.com");
            Long memberId = lastInsertedId();

            jdbcTemplate.update(
                "INSERT INTO workspaces (member_id) VALUES (?)", memberId);
            return new WorkspaceFixture(memberId, lastInsertedId());
        });
    }

    private void deleteFixture(TransactionTemplate transaction, WorkspaceFixture fixture) {
        transaction.executeWithoutResult(status -> {
            jdbcTemplate.update("""
                    DELETE event
                    FROM work_events event
                    JOIN production_jobs job ON job.id = event.job_id
                    JOIN support_rooms room ON room.id = job.room_id
                    WHERE room.workspace_id = ?
                    """, fixture.workspaceId());
            jdbcTemplate.update("""
                    DELETE job
                    FROM production_jobs job
                    JOIN support_rooms room ON room.id = job.room_id
                    WHERE room.workspace_id = ?
                    """, fixture.workspaceId());
            jdbcTemplate.update(
                "DELETE FROM support_rooms WHERE workspace_id = ?", fixture.workspaceId());
            jdbcTemplate.update(
                "DELETE FROM bots WHERE workspace_id = ?", fixture.workspaceId());
            jdbcTemplate.update(
                "DELETE FROM workspaces WHERE id = ?", fixture.workspaceId());
            jdbcTemplate.update(
                "DELETE FROM members WHERE id = ?", fixture.memberId());
        });
    }

    private Long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private record WorkspaceFixture(Long memberId, Long workspaceId) {
    }
}
