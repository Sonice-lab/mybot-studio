package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.knowledge.entity.GenerationRun;
import com.ragdesk.platform.knowledge.entity.GenerationRunStatus;
import com.ragdesk.platform.knowledge.entity.KnowledgeVersion;
import com.ragdesk.platform.knowledge.entity.KnowledgeVersionStatus;
import com.ragdesk.platform.knowledge.pdf.PageText;
import com.ragdesk.platform.knowledge.repository.GenerationRunRepository;
import com.ragdesk.platform.knowledge.repository.KnowledgeVersionRepository;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

// 생성 실행 흐름 (#42 GenerationWorker). PDF 추출(#35) 전이라 가짜 페이지를 넣어 확인. Docker 필요
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class GenerationWorkerTest {

    @Autowired
    private GenerationWorker generationWorker;

    @Autowired
    private GenerationTx generationTx;

    @Autowired
    private GenerationService generationService;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private GenerationRunRepository generationRunRepository;

    @Autowired
    private KnowledgeVersionRepository knowledgeVersionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    private Long runId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update(
                "INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')",
                "https://accounts.google.com", UUID.randomUUID().toString(), "test@example.com");
        Long memberId = lastId();
        jdbcTemplate.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        Long workspaceId = lastId();
        Long botId = chatbotService.createCandidateBot(workspaceId);
        jdbcTemplate.update(
                "INSERT INTO support_rooms (workspace_id, bot_id, type, status, last_activity_at) VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))",
                workspaceId, botId);
        Long roomId = lastId();
        jdbcTemplate.update(
                "INSERT INTO production_jobs (room_id, bot_id, kind, status) VALUES (?, ?, 'INITIAL', 'PAID')",
                roomId, botId);
        Long jobId = lastId();
        jdbcTemplate.update("""
                INSERT INTO submissions (job_id, version, object_key, filename, size_bytes, page_count,
                                         sha256, site_name, contact_text, submitted_by)
                VALUES (?, 1, ?, 'guide.pdf', 1000, 3, ?, '테스트 상점', '010-0000-0000', ?)
                """,
                jobId, UUID.randomUUID().toString(), new byte[32], memberId);
        Long submissionId = lastId();

        runId = generationService.enqueueGeneration(jobId, botId, submissionId);
    }

    @Test
    void 페이지를_청킹하면_성공하고_실패_페이지_수가_기록된다() {
        generationWorker.process(runId, () -> List.of(
                new PageText(1, "제1조 (목적) 이 약관은 서비스 조건을 정한다.", false),
                new PageText(2, "", true),
                new PageText(3, "제2조 (환불) 구매 후 7일 이내 환불할 수 있다.", false)));

        GenerationRun run = reloadRun();
        assertThat(run.getStatus()).isEqualTo(GenerationRunStatus.SUCCEEDED);
        KnowledgeVersion version = knowledgeVersionRepository.findById(run.getKnowledgeVersionId()).orElseThrow();
        assertThat(version.getStatus()).isEqualTo(KnowledgeVersionStatus.READY);
        assertThat(version.getFailedPages()).isEqualTo(1);
    }

    @Test
    void 글을_하나도_못_뽑으면_NO_EXTRACTABLE_TEXT로_실패한다() {
        generationWorker.process(runId, () -> List.of(new PageText(1, "", true), new PageText(2, "", true)));

        assertFailedWith(GenerationWorker.NO_TEXT);
    }

    @Test
    void PDF_추출기가_아직_없으면_실패로_기록된다() {
        generationWorker.run(runId);

        assertFailedWith(GenerationWorker.EXTRACTOR_NOT_READY);
    }

    @Test
    void 예상하지_못한_오류는_INTERNAL_ERROR로_실패한다() {
        generationWorker.process(runId, () -> {
            throw new IllegalStateException("저장소 연결 끊김");
        });

        assertFailedWith(GenerationWorker.INTERNAL_ERROR);
    }

    @Test
    void 이미_다른_곳이_실행_중이면_아무것도_하지_않는다() {
        generationTx.claim(runId);
        AtomicBoolean extracted = new AtomicBoolean(false);

        generationWorker.process(runId, () -> {
            extracted.set(true);
            return List.of();
        });

        assertThat(extracted).isFalse();
        assertThat(reloadRun().getStatus()).isEqualTo(GenerationRunStatus.RUNNING);
    }

    private void assertFailedWith(String errorCode) {
        GenerationRun run = reloadRun();
        assertThat(run.getStatus()).isEqualTo(GenerationRunStatus.FAILED);
        assertThat(run.getErrorCode()).isEqualTo(errorCode);
        KnowledgeVersion version = knowledgeVersionRepository.findById(run.getKnowledgeVersionId()).orElseThrow();
        assertThat(version.getStatus()).isEqualTo(KnowledgeVersionStatus.FAILED);
    }

    private GenerationRun reloadRun() {
        entityManager.flush();
        entityManager.clear();
        return generationRunRepository.findById(runId).orElseThrow();
    }

    private Long lastId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
