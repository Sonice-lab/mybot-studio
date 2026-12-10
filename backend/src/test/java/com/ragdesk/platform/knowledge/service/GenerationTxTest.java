package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.entity.GenerationRun;
import com.ragdesk.platform.knowledge.entity.GenerationRunStatus;
import com.ragdesk.platform.knowledge.entity.KnowledgeVersion;
import com.ragdesk.platform.knowledge.entity.KnowledgeVersionStatus;
import com.ragdesk.platform.knowledge.repository.GenerationRunRepository;
import com.ragdesk.platform.knowledge.repository.KnowledgeVersionRepository;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

// 생성 실행 상태 트랜잭션 (#42 claim·finish·fail·재기동 복구). 실제 MySQL 사용, Docker 필요
// 두 스레드 동시 claim은 커밋이 필요해서 실행기 작업 때 따로 테스트
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class GenerationTxTest {

    @Autowired
    private GenerationTx generationTx;

    @Autowired
    private GenerationService generationService;

    @Autowired
    private GenerationRecovery generationRecovery;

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
    private Long jobId;

    // GenerationServiceTest와 같은 재료(회원 → 워크스페이스 → 챗봇 → 상담방 → 작업 → 제출) 후 실행 1건 등록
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
        jobId = lastId();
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
    void 대기_중인_실행을_claim하면_실행_중이_된다() {
        assertThat(generationTx.claim(runId)).isTrue();

        GenerationRun run = reloadRun();
        assertThat(run.getStatus()).isEqualTo(GenerationRunStatus.RUNNING);
        assertThat(run.getStartedAt()).isNotNull();
        assertThat(jobStatus()).isEqualTo("GENERATING");
    }

    @Test
    void 환불_중인_작업이면_claim이_INVALID_STATE() {
        jdbcTemplate.update("UPDATE production_jobs SET status = 'REFUNDING' WHERE id = ?", jobId);

        assertThatThrownBy(() -> generationTx.claim(runId))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 대기_중인_실행을_거절하면_실행과_후보_지식이_FAILED_작업은_그대로() {
        generationTx.reject(runId, "JOB_NOT_GENERATABLE");

        GenerationRun run = reloadRun();
        assertThat(run.getStatus()).isEqualTo(GenerationRunStatus.FAILED);
        assertThat(run.getErrorCode()).isEqualTo("JOB_NOT_GENERATABLE");
        assertThat(run.getRunningSlot()).isNull();
        KnowledgeVersion version = knowledgeVersionRepository.findById(run.getKnowledgeVersionId()).orElseThrow();
        assertThat(version.getStatus()).isEqualTo(KnowledgeVersionStatus.FAILED);
        assertThat(jobStatus()).isEqualTo("PAID");
    }

    @Test
    void 이미_시작한_실행은_거절할_수_없다() {
        claimAndFlush();

        assertThatThrownBy(() -> generationTx.reject(runId, "JOB_NOT_GENERATABLE"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 이미_claim된_실행은_다시_claim해도_false() {
        claimAndFlush();

        assertThat(generationTx.claim(runId)).isFalse();
    }

    @Test
    void 성공하면_실행은_SUCCEEDED_후보_지식은_READY() {
        claimAndFlush();

        generationTx.finish(runId, 2);

        GenerationRun run = reloadRun();
        assertThat(run.getStatus()).isEqualTo(GenerationRunStatus.SUCCEEDED);
        assertThat(run.getEndedAt()).isNotNull();
        assertThat(run.getRunningSlot()).isNull();
        KnowledgeVersion version = knowledgeVersionRepository.findById(run.getKnowledgeVersionId()).orElseThrow();
        assertThat(version.getStatus()).isEqualTo(KnowledgeVersionStatus.READY);
        assertThat(version.getFailedPages()).isEqualTo(2);
        assertThat(jobStatus()).isEqualTo("TESTING");
    }

    @Test
    void 실패하면_오류_코드가_남고_후보_지식은_FAILED() {
        claimAndFlush();

        generationTx.fail(runId, "PDF_EXTRACT_FAILED");

        GenerationRun run = reloadRun();
        assertThat(run.getStatus()).isEqualTo(GenerationRunStatus.FAILED);
        assertThat(run.getErrorCode()).isEqualTo("PDF_EXTRACT_FAILED");
        assertThat(run.getRunningSlot()).isNull();
        KnowledgeVersion version = knowledgeVersionRepository.findById(run.getKnowledgeVersionId()).orElseThrow();
        assertThat(version.getStatus()).isEqualTo(KnowledgeVersionStatus.FAILED);
        assertThat(jobStatus()).isEqualTo("GENERATION_FAILED");
    }

    @Test
    void 실패하면_운영자에게_생성_실패_알림이_1건_간다() {
        jdbcTemplate.update(
                "INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, 'ADMIN', 'ACTIVE')",
                "https://accounts.google.com", UUID.randomUUID().toString(), "admin@example.com");
        Long adminId = lastId();
        claimAndFlush();

        generationTx.fail(runId, "PDF_EXTRACT_FAILED");

        entityManager.flush();
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE member_id = ? AND type = 'GENERATION_FAILED' AND event_key = ?",
                Integer.class, adminId, "GENERATION_FAILED:run:" + runId);
        assertThat(count).isEqualTo(1);
    }

    @Test
    void 서버가_켜지기_전에_시작한_실행은_재기동_복구가_실패로_끝낸다() {
        claimAndFlush();
        jdbcTemplate.update("UPDATE generation_runs SET started_at = '2020-01-01 00:00:00' WHERE id = ?", runId);

        generationRecovery.failInterrupted();

        GenerationRun run = reloadRun();
        assertThat(run.getStatus()).isEqualTo(GenerationRunStatus.FAILED);
        assertThat(run.getErrorCode()).isEqualTo(GenerationRecovery.INTERRUPTED_BY_RESTART);
        assertThat(jobStatus()).isEqualTo("GENERATION_FAILED");
    }

    @Test
    void 서버가_켜진_뒤_시작한_실행은_재기동_복구가_건드리지_않는다() {
        claimAndFlush();

        generationRecovery.failInterrupted();

        assertThat(reloadRun().getStatus()).isEqualTo(GenerationRunStatus.RUNNING);
    }

    @Test
    void claim_안_된_실행을_끝내려_하면_INVALID_STATE() {
        assertThatThrownBy(() -> generationTx.finish(runId, 0))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 없는_실행을_실패_처리하면_RESOURCE_NOT_FOUND() {
        assertThatThrownBy(() -> generationTx.fail(Long.MAX_VALUE, "X"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    // 1차 캐시를 비우고 DB에서 다시 읽어, 실제로 저장됐는지 확인
    private GenerationRun reloadRun() {
        entityManager.flush();
        entityManager.clear();
        return generationRunRepository.findById(runId).orElseThrow();
    }

    // 실제로는 claim과 finish·fail이 따로 커밋됨. 이 테스트는 한 트랜잭션이라 flush로 커밋을 흉내 냄
    // (안 하면 markTesting의 refresh가 아직 DB에 안 쓴 GENERATING을 PAID로 덮어씀)
    private void claimAndFlush() {
        generationTx.claim(runId);
        entityManager.flush();
    }

    // 작업 상태는 JPA가 아직 DB에 안 쓴 변경이 있을 수 있어 flush 후 SQL로 직접 읽음
    private String jobStatus() {
        entityManager.flush();
        return jdbcTemplate.queryForObject("SELECT status FROM production_jobs WHERE id = ?", String.class, jobId);
    }

    private Long lastId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
