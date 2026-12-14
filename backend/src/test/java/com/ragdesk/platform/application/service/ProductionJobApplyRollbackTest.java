package com.ragdesk.platform.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verifyNoInteractions;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.application.entity.WorkEvent;
import com.ragdesk.platform.application.repository.WorkEventRepository;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.support.service.SupportRoomService;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ProductionJobApplyRollbackTest {

    @Autowired
    private ProductionJobService productionJobService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoSpyBean
    private SupportRoomService supportRoomService;

    @MockitoBean
    private WorkEventRepository workEventRepository;

    @MockitoBean
    private NotificationService notificationService;

    private TransactionTemplate transaction;
    private Long customerId;
    private Long workspaceId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {
            String subject = UUID.randomUUID().toString();

            jdbc.update("""
                INSERT INTO members (issuer, subject, email, role, status)
                VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')
                """, "https://accounts.google.com", subject, subject + "@example.com");
            customerId = lastInsertedId();

            jdbc.update(
                "INSERT INTO workspaces (member_id) VALUES (?)", customerId);
            workspaceId = lastInsertedId();
        });
    }

    @AfterEach
    void cleanUp() {
        transaction.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM work_events WHERE actor_id = ?", customerId);

            jdbc.update("""
                DELETE job
                FROM production_jobs job
                JOIN support_rooms room ON room.id = job.room_id
                WHERE room.workspace_id = ?
                """, workspaceId);

            jdbc.update(
                "DELETE FROM support_rooms WHERE workspace_id = ?", workspaceId);
            jdbc.update("DELETE FROM bots WHERE workspace_id = ?", workspaceId);
            jdbc.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
            jdbc.update("DELETE FROM members WHERE id = ?", customerId);
        });
    }

    @Test
    void 상담방_생성_도중_실패하면_후보_챗봇과_상담방을_롤백한다() {
        IllegalStateException failure = new IllegalStateException("상담방 생성 실패");

        SupportRoomService roomSpy =
            AopTestUtils.getUltimateTargetObject(supportRoomService);

        doAnswer(invocation -> {
            Long roomId = (Long) invocation.callRealMethod();

            // 실제 챗봇과 상담방이 저장된 뒤 예외를 발생시킨다.
            assertThat(roomId).isNotNull();
            assertThat(countBots()).isEqualTo(1L);
            assertThat(countRooms()).isEqualTo(1L);

            throw failure;
        }).when(roomSpy).createProductionRoom(eq(workspaceId), anyLong());

        assertThatThrownBy(() -> productionJobService.apply(customer()))
            .isSameAs(failure);

        assertNoApplicationData();
        verifyNoInteractions(workEventRepository, notificationService);
    }

    @Test
    void 신청_이력_저장에_실패하면_후보_챗봇과_상담방과_작업을_롤백한다() {
        IllegalStateException failure = new IllegalStateException("신청 이력 저장 실패");

        doAnswer(invocation -> {
            WorkEvent event = invocation.getArgument(0);

            // 이력을 저장하기 전에 작업까지 실제로 INSERT됐는지 확인한다.
            assertThat(countBots()).isEqualTo(1L);
            assertThat(countRooms()).isEqualTo(1L);
            assertThat(countJobs()).isEqualTo(1L);
            assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM production_jobs WHERE id = ?",
                Long.class, event.getJobId()
            )).isEqualTo(1L);

            throw failure;
        }).when(workEventRepository).save(any(WorkEvent.class));

        assertThatThrownBy(() -> productionJobService.apply(customer()))
            .isSameAs(failure);

        assertNoApplicationData();
        verifyNoInteractions(notificationService);
    }

    private void assertNoApplicationData() {
        assertThat(countBots()).as("후보 챗봇 수").isZero();
        assertThat(countRooms()).as("제작 상담방 수").isZero();
        assertThat(countJobs()).as("제작 작업 수").isZero();
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM work_events WHERE actor_id = ?",
            Long.class, customerId
        )).as("신청 이력 수").isZero();
    }

    private Long countBots() {
        return jdbc.queryForObject(
            "SELECT COUNT(*) FROM bots WHERE workspace_id = ?", Long.class, workspaceId);
    }

    private Long countRooms() {
        return jdbc.queryForObject(
            "SELECT COUNT(*) FROM support_rooms WHERE workspace_id = ?",
            Long.class, workspaceId);
    }

    private Long countJobs() {
        return jdbc.queryForObject("""
            SELECT COUNT(*)
            FROM production_jobs job
            JOIN support_rooms room ON room.id = job.room_id
            WHERE room.workspace_id = ?
            """, Long.class, workspaceId);
    }

    private LoginUser customer() {
        return new LoginUser(customerId, Role.CLIENT);
    }

    private Long lastInsertedId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
