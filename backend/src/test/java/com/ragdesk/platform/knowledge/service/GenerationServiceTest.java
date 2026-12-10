package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.knowledge.dto.GenerationRunView;
import com.ragdesk.platform.knowledge.entity.GenerationRun;
import com.ragdesk.platform.knowledge.entity.GenerationRunStatus;
import com.ragdesk.platform.knowledge.entity.KnowledgeVersion;
import com.ragdesk.platform.knowledge.entity.KnowledgeVersionStatus;
import com.ragdesk.platform.knowledge.repository.GenerationRunRepository;
import com.ragdesk.platform.knowledge.repository.KnowledgeVersionRepository;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// 지식 생성 작업 등록 계약 (#42 enqueueGeneration). 실제 MySQL 사용, Docker 필요
// @Transactional: 테스트마다 롤백 + enqueueGeneration(MANDATORY)이 요구하는 트랜잭션 제공
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class GenerationServiceTest {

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

    private Long botId;
    private Long jobId;
    private Long submissionId;

    // FK 때문에 회원 → 워크스페이스 → 챗봇 → 상담방 → 제작 작업 → 제출 자료 순서로 넣음
    // (account·application 엔티티는 다른 담당이라 SQL로)
    @BeforeEach
    void setUp() {
        jdbcTemplate.update(
                "INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')",
                "https://accounts.google.com", UUID.randomUUID().toString(), "test@example.com");
        Long memberId = lastId();
        jdbcTemplate.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        Long workspaceId = lastId();

        botId = chatbotService.createCandidateBot(workspaceId);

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
        submissionId = lastId();
    }

    @Test
    void 결제_확정되면_대기_실행과_만드는_중인_버전이_1건씩_생긴다() {
        Long runId = generationService.enqueueGeneration(jobId, botId, submissionId);

        GenerationRun run = generationRunRepository.findById(runId).orElseThrow();
        assertThat(run.getJobId()).isEqualTo(jobId);
        assertThat(run.getStatus()).isEqualTo(GenerationRunStatus.QUEUED);
        assertThat(run.getAttempt()).isEqualTo(1);
        assertThat(run.getRunningSlot()).isEqualTo(1);

        KnowledgeVersion version = knowledgeVersionRepository.findById(run.getKnowledgeVersionId()).orElseThrow();
        assertThat(version.getBotId()).isEqualTo(botId);
        assertThat(version.getSubmissionId()).isEqualTo(submissionId);
        assertThat(version.getStatus()).isEqualTo(KnowledgeVersionStatus.BUILDING);
        assertThat(version.getVersion()).isEqualTo(1);
    }

    @Test
    void 같은_작업으로_두_번_호출하면_기존_실행_id를_돌려주고_1건만_남는다() {
        Long first = generationService.enqueueGeneration(jobId, botId, submissionId);
        Long second = generationService.enqueueGeneration(jobId, botId, submissionId);

        assertThat(second).isEqualTo(first);
        assertThat(countWhere("generation_runs", "job_id", jobId)).isEqualTo(1);
        assertThat(countWhere("knowledge_versions", "bot_id", botId)).isEqualTo(1);
    }

    @Test
    void 후보_버전에_지금_청킹_설정이_기록된다() {
        Long runId = generationService.enqueueGeneration(jobId, botId, submissionId);
        Long versionId = generationRunRepository.findById(runId).orElseThrow().getKnowledgeVersionId();
        generationRunRepository.flush();

        // 테스트 설정은 application.yml 그대로 (rag.chunk 800·100)
        Integer size = jdbcTemplate.queryForObject(
                "SELECT JSON_EXTRACT(chunk_config, '$.size') FROM knowledge_versions WHERE id = ?", Integer.class, versionId);
        Integer overlap = jdbcTemplate.queryForObject(
                "SELECT JSON_EXTRACT(chunk_config, '$.overlap') FROM knowledge_versions WHERE id = ?", Integer.class, versionId);
        assertThat(size).isEqualTo(800);
        assertThat(overlap).isEqualTo(100);
    }

    @Test
    void 실행_목록은_최신순이고_ID는_문자열() {
        Long first = enqueueAndEnd();
        Long second = generationService.enqueueGeneration(jobId, botId, submissionId);

        CursorPage<GenerationRunView> page = generationService.getRuns(jobId, null);

        assertThat(page.items()).extracting(GenerationRunView::id)
                .containsExactly(String.valueOf(second), String.valueOf(first));
        assertThat(page.nextCursor()).isNull();
    }

    @Test
    void 커서를_주면_그보다_오래된_실행만() {
        Long first = enqueueAndEnd();
        Long second = generationService.enqueueGeneration(jobId, botId, submissionId);

        CursorPage<GenerationRunView> page = generationService.getRuns(jobId, cursorOf(second));

        assertThat(page.items()).extracting(GenerationRunView::id).containsExactly(String.valueOf(first));
    }

    @Test
    void 잘못된_커서면_VALIDATION_FAILED() {
        assertThatThrownBy(() -> generationService.getRuns(jobId, "not-a-cursor!"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.VALIDATION_FAILED);
    }

    // 1회차를 등록하고 끝난 것처럼 만듦 (running_slot을 비워야 같은 작업에 2회차를 등록할 수 있음)
    private Long enqueueAndEnd() {
        Long runId = generationService.enqueueGeneration(jobId, botId, submissionId);
        jdbcTemplate.update("UPDATE generation_runs SET status = 'FAILED', running_slot = NULL WHERE id = ?", runId);
        return runId;
    }

    // 서비스와 같은 형식 (id를 Base64url로)
    private static String cursorOf(Long id) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(String.valueOf(id).getBytes(StandardCharsets.UTF_8));
    }

    // 트랜잭션을 끄고 호출 → DB에 닿기 전에 예외라 재료 id는 의미 없음
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void 트랜잭션_밖에서_호출하면_예외() {
        assertThatThrownBy(() -> generationService.enqueueGeneration(1L, 1L, 1L))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private Long lastId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private int countWhere(String table, String column, Long value) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE " + column + " = ?", Integer.class, value);
    }
}
