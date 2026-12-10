package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.knowledge.pdf.PageText;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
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

// 작업이 환불 중일 때 Worker가 실행을 거절하는 흐름 (#42). Docker 필요
// claim 롤백 → reject 커밋이 실제로 일어나야 해서 테스트 트랜잭션 없이 커밋하고, 끝나면 직접 지움
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class GenerationWorkerRejectTest {

    @Autowired
    private GenerationWorker generationWorker;

    @Autowired
    private GenerationService generationService;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    // 준비 단계 커밋 때 백그라운드 실행이 끼어들지 않게 가짜로 바꿈 (이 테스트는 process를 직접 부름)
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
                    "https://accounts.google.com", UUID.randomUUID().toString(), "reject@example.com");
            memberId = lastId();
            jdbcTemplate.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
            workspaceId = lastId();
            botId = chatbotService.createCandidateBot(workspaceId);
            jdbcTemplate.update(
                    "INSERT INTO support_rooms (workspace_id, bot_id, type, status, last_activity_at) VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))",
                    workspaceId, botId);
            roomId = lastId();
            // 결제 뒤 실행이 돌기 전에 손님이 환불을 요청한 상황
            jdbcTemplate.update(
                    "INSERT INTO production_jobs (room_id, bot_id, kind, status) VALUES (?, ?, 'INITIAL', 'REFUNDING')",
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
            jdbcTemplate.update("DELETE FROM notifications WHERE event_key = ?", "GENERATION_FAILED:run:" + runId);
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
    void 환불_중인_작업이면_PDF를_읽지_않고_실행을_거절한다() {
        AtomicBoolean extracted = new AtomicBoolean(false);

        generationWorker.process(runId, () -> {
            extracted.set(true);
            return List.of(new PageText(1, "제1조 (목적) 내용", false));
        });

        assertThat(extracted).isFalse();
        assertThat(queryString("SELECT status FROM generation_runs WHERE id = ?", runId)).isEqualTo("FAILED");
        assertThat(queryString("SELECT error_code FROM generation_runs WHERE id = ?", runId))
                .isEqualTo(GenerationWorker.JOB_NOT_GENERATABLE);
        assertThat(queryString(
                "SELECT kv.status FROM knowledge_versions kv JOIN generation_runs g ON g.knowledge_version_id = kv.id WHERE g.id = ?",
                runId)).isEqualTo("FAILED");
        assertThat(queryString("SELECT status FROM production_jobs WHERE id = ?", jobId)).isEqualTo("REFUNDING");
    }

    @Test
    void 거절된_실행은_다시_돌려도_아무것도_하지_않는다() {
        generationWorker.process(runId, List::of);
        AtomicBoolean extracted = new AtomicBoolean(false);

        generationWorker.process(runId, () -> {
            extracted.set(true);
            return List.of();
        });

        assertThat(extracted).isFalse();
        assertThat(queryString("SELECT status FROM generation_runs WHERE id = ?", runId)).isEqualTo("FAILED");
    }

    private String queryString(String sql, Long id) {
        return jdbcTemplate.queryForObject(sql, String.class, id);
    }

    private Long lastId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
