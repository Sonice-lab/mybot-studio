package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

// 같은 실행을 두 스레드가 동시에 claim해도 한 곳만 실행권을 얻는지 (#42). Docker 필요
// 각 스레드가 따로 커밋해야 진짜 경쟁이 되므로 테스트 트랜잭션 없이 커밋하고, 끝나면 직접 지움
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class GenerationClaimConcurrencyTest {

    @Autowired
    private GenerationTx generationTx;

    @Autowired
    private GenerationService generationService;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    // 준비 단계 커밋 때 백그라운드 실행이 먼저 claim해 버리지 않게 가짜로 바꿈
    @MockitoBean
    private GenerationDispatcher generationDispatcher;

    private TransactionTemplate transaction;
    private Long memberId;
    private Long workspaceId;
    private Long botId;
    private Long roomId;
    private Long jobId;
    private Long submissionId;
    private Long runId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            jdbcTemplate.update(
                    "INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')",
                    "https://accounts.google.com", UUID.randomUUID().toString(), "claim@example.com");
            memberId = lastId();
            jdbcTemplate.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
            workspaceId = lastId();
            botId = chatbotService.createCandidateBot(workspaceId);
            jdbcTemplate.update(
                    "INSERT INTO support_rooms (workspace_id, bot_id, type, status, last_activity_at) VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))",
                    workspaceId, botId);
            roomId = lastId();
            jdbcTemplate.update(
                    "INSERT INTO production_jobs (room_id, bot_id, kind, status) VALUES (?, ?, 'INITIAL', 'PAID')",
                    roomId, botId);
            jobId = lastId();
            jdbcTemplate.update("""
                    INSERT INTO submissions (job_id, version, object_key, filename, size_bytes, page_count,
                                             sha256, site_name, contact_text, submitted_by)
                    VALUES (?, 1, ?, 'guide.pdf', 1000, 3, ?, '테스트 상점', '010-0000-0000', ?)
                    """,
                    jobId, UUID.randomUUID().toString(), new byte[32], memberId);
            submissionId = lastId();
            runId = generationService.enqueueGeneration(jobId, botId, submissionId);
        });
    }

    @AfterEach
    void cleanUp() {
        transaction.executeWithoutResult(status -> {
            jdbcTemplate.update("DELETE FROM generation_runs WHERE job_id = ?", jobId);
            jdbcTemplate.update("DELETE FROM knowledge_versions WHERE bot_id = ?", botId);
            jdbcTemplate.update("DELETE FROM submissions WHERE id = ?", submissionId);
            jdbcTemplate.update("DELETE FROM production_jobs WHERE id = ?", jobId);
            jdbcTemplate.update("DELETE FROM support_rooms WHERE id = ?", roomId);
            jdbcTemplate.update("DELETE FROM bots WHERE id = ?", botId);
            jdbcTemplate.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
            jdbcTemplate.update("DELETE FROM members WHERE id = ?", memberId);
        });
    }

    @Test
    void 두_스레드가_동시에_claim해도_한_곳만_성공한다() throws Exception {
        CountDownLatch start = new CountDownLatch(1);   // 출발 신호: 둘 다 준비되면 한 번에 출발
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(threads.submit(() -> {
                    start.await();
                    return generationTx.claim(runId);
                }));
            }
            start.countDown();   // 땅!

            List<Boolean> claimed = new ArrayList<>();
            for (Future<Boolean> result : results) {
                claimed.add(result.get(10, TimeUnit.SECONDS));
            }
            assertThat(claimed).containsExactlyInAnyOrder(true, false);
        } finally {
            threads.shutdownNow();
        }

        assertThat(jdbcTemplate.queryForObject("SELECT status FROM generation_runs WHERE id = ?", String.class, runId))
                .isEqualTo("RUNNING");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM production_jobs WHERE id = ?", String.class, jobId))
                .isEqualTo("GENERATING");
    }

    private Long lastId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
