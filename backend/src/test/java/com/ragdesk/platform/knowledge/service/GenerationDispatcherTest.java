package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.knowledge.pdf.PdfExtractionException;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

// 등록 트랜잭션 커밋 뒤 백그라운드 실행 (#42). 커밋이 실제로 일어나야 해서 테스트 트랜잭션 없이 커밋하고 직접 지움. Docker 필요
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class GenerationDispatcherTest {

    @Autowired
    private GenerationService generationService;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    // 진짜 Worker를 그대로 쓰되, 불렸는지 확인할 수 있게 감쌈
    @MockitoSpyBean
    private GenerationWorker generationWorker;

    // 진짜 배달원을 쓰되, 필요한 테스트에서만 "벨 듣기"를 꺼서 신호를 놓친 상황을 만듦
    @MockitoSpyBean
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
                    "https://accounts.google.com", UUID.randomUUID().toString(), "dispatch@example.com");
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
        });
    }

    @AfterEach
    void cleanUp() {
        transaction.executeWithoutResult(status -> {
            if (runId != null) {
                jdbcTemplate.update("DELETE FROM notifications WHERE event_key = ?", "GENERATION_FAILED:run:" + runId);
            }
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
    void 등록이_커밋되면_백그라운드에서_실행된다() throws InterruptedException {
        runId = transaction.execute(status -> generationService.enqueueGeneration(jobId, botId, submissionId));

        // 테스트 제출본의 원본 파일이 저장소에 없어 실행은 STORAGE_READ_FAILED로 끝남. 끝났다는 것 = 누군가 실행했다는 것
        waitUntilRunEnds();
        assertThat(query("SELECT status FROM generation_runs WHERE id = ?", runId)).isEqualTo("FAILED");
        assertThat(query("SELECT error_code FROM generation_runs WHERE id = ?", runId))
                .isEqualTo(PdfExtractionException.Reason.STORAGE_READ_FAILED.name());
        assertThat(query("SELECT status FROM production_jobs WHERE id = ?", jobId)).isEqualTo("GENERATION_FAILED");
    }

    @Test
    void 등록이_롤백되면_실행하지_않는다() {
        transaction.executeWithoutResult(status -> {
            generationService.enqueueGeneration(jobId, botId, submissionId);
            status.setRollbackOnly();
        });

        verify(generationWorker, after(1000).never()).run(any());
        assertThat(query("SELECT status FROM production_jobs WHERE id = ?", jobId)).isEqualTo("PAID");
    }

    @Test
    void 신호를_놓쳐도_재확인하면_대기_중인_실행이_돌아간다() throws InterruptedException {
        doNothing().when(generationDispatcher).onQueued(any());   // 벨이 울려도 못 들음
        runId = transaction.execute(status -> generationService.enqueueGeneration(jobId, botId, submissionId));

        verify(generationWorker, after(500).never()).run(any());
        assertThat(query("SELECT status FROM generation_runs WHERE id = ?", runId)).isEqualTo("QUEUED");

        generationDispatcher.resubmitQueued();   // 1분 재확인 스케줄러가 하는 일

        waitUntilRunEnds();
        assertThat(query("SELECT error_code FROM generation_runs WHERE id = ?", runId))
                .isEqualTo(PdfExtractionException.Reason.STORAGE_READ_FAILED.name());
    }

    // 백그라운드 스레드가 끝낼 때까지 최대 10초 기다림
    private void waitUntilRunEnds() throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            String status = query("SELECT status FROM generation_runs WHERE id = ?", runId);
            if (!"QUEUED".equals(status) && !"RUNNING".equals(status)) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("10초 안에 실행이 끝나지 않음");
    }

    private String query(String sql, Long id) {
        return jdbcTemplate.queryForObject(sql, String.class, id);
    }

    private Long lastId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
