package com.ragdesk.platform.knowledge.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.knowledge.entity.TestQuestionKind;
import com.ragdesk.platform.knowledge.entity.TestReasonCode;
import com.ragdesk.platform.knowledge.entity.TestResult;
import com.ragdesk.platform.knowledge.entity.TestRun;
import com.ragdesk.platform.knowledge.entity.TestRunStatus;
import com.ragdesk.platform.knowledge.service.GenerationService;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

// TestRun·TestResult 저장·조회(JSON 포함)와 "작업당 진행 중 실행 1건" 제약 (#45). Docker 필요
// test_runs가 작업·지식 버전·설정을, test_results가 질문을 FK로 걸어서 setUp에서 먼저 만듦 (ChunkRepositoryTest와 같은 방식)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class TestRunRepositoryTest {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);

    @Autowired TestRunRepository testRunRepository;
    @Autowired TestResultRepository testResultRepository;
    @Autowired GenerationRunRepository generationRunRepository;
    @Autowired GenerationService generationService;
    @Autowired ChatbotService chatbotService;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager entityManager;

    private Long jobId;
    private Long versionId;
    private Long settingId;
    private Long questionId;

    @BeforeEach
    void setUp() {
        jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')",
                "https://accounts.google.com", UUID.randomUUID().toString(), "test@example.com");
        Long memberId = lastId();
        jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        Long workspaceId = lastId();
        Long botId = chatbotService.createCandidateBot(workspaceId);
        jdbc.update("INSERT INTO support_rooms (workspace_id, bot_id, type, status, last_activity_at) VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))",
                workspaceId, botId);
        Long roomId = lastId();
        jdbc.update("INSERT INTO production_jobs (room_id, bot_id, kind, status) VALUES (?, ?, 'INITIAL', 'PAID')",
                roomId, botId);
        jobId = lastId();
        jdbc.update("""
                INSERT INTO submissions (job_id, version, object_key, filename, size_bytes, page_count,
                                         sha256, site_name, contact_text, submitted_by)
                VALUES (?, 1, ?, 'guide.pdf', 1000, 3, ?, '테스트 상점', '010-0000-0000', ?)
                """,
                jobId, UUID.randomUUID().toString(), new byte[32], memberId);
        Long submissionId = lastId();
        Long runId = generationService.enqueueGeneration(jobId, botId, submissionId);
        versionId = generationRunRepository.findById(runId).orElseThrow().getKnowledgeVersionId();
        jdbc.update("""
                INSERT INTO bot_settings (bot_id, revision, bot_name, site_name, contact_text, welcome, color, retrieval_config)
                VALUES (?, 1, '테스트 봇', '테스트 상점', '010-0000-0000', '안녕하세요', '#000000', '{}')
                """, botId);
        settingId = lastId();
        jdbc.update("INSERT INTO test_questions (submission_id, text, author_id, kind) VALUES (?, '환불은 언제 되나요?', ?, 'CUSTOMER')",
                submissionId, memberId);
        questionId = lastId();
    }

    // 저장 후 DB에서 다시 읽어도 JSON(질문 묶음·기대 페이지·근거)이 그대로
    @Test
    void 실행과_질문별_결과를_저장하고_그대로_읽는다() {
        List<TestRun.QuestionSnapshot> snapshot = List.of(
                new TestRun.QuestionSnapshot(questionId, TestQuestionKind.CUSTOMER, "환불은 언제 되나요?", List.of(2, 3)),
                new TestRun.QuestionSnapshot(questionId, TestQuestionKind.OUTSIDE, "오늘 날씨 어때?", null));
        Long runId = testRunRepository.save(newRun(snapshot)).getId();
        List<TestResult.Evidence> evidence = List.of(new TestResult.Evidence(55L, 2, 3, 0.62));
        testResultRepository.save(TestResult.builder()
                .testRunId(runId).questionId(questionId).questionSnapshot("환불은 언제 되나요?")
                .reasonCode(TestReasonCode.EXPECTED_PAGE_MATCH).expectedPagesSnapshot(List.of(2, 3))
                .kind(TestQuestionKind.CUSTOMER).passed(true).evidence(evidence).now(NOW)
                .build());
        entityManager.flush();
        entityManager.clear(); // 1차 캐시를 비워 진짜 DB 값을 읽게 함

        TestRun run = testRunRepository.findById(runId).orElseThrow();
        assertThat(run.getStatus()).isEqualTo(TestRunStatus.QUEUED);
        assertThat(run.getRunningSlot()).isEqualTo(1);
        assertThat(run.getQuestionSetSnapshot()).isEqualTo(snapshot);
        assertThat(run.getCreatedAt()).isEqualTo(NOW);

        List<TestResult> results = testResultRepository.findByTestRunIdOrderByIdAsc(runId);
        assertThat(results).hasSize(1);
        assertThat(results.get(0).getReasonCode()).isEqualTo(TestReasonCode.EXPECTED_PAGE_MATCH);
        assertThat(results.get(0).getExpectedPagesSnapshot()).containsExactly(2, 3);
        assertThat(results.get(0).getEvidence()).isEqualTo(evidence);
    }

    // UNIQUE(job_id, running_slot): 같은 작업에 진행 중 실행을 두 개 넣으면 DB가 거절
    @Test
    void 같은_작업에_진행_중_실행은_하나만_넣을_수_있다() {
        testRunRepository.saveAndFlush(newRun(List.of()));

        assertThatThrownBy(() -> testRunRepository.saveAndFlush(newRun(List.of())))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // 끝나면 슬롯이 null → 진행 중 없음, 다음 실행을 넣을 수 있음 (#57 질문 수정 409 판단에 씀)
    @Test
    void 끝난_실행은_진행_중으로_치지_않는다() {
        TestRun run = testRunRepository.saveAndFlush(newRun(List.of()));
        assertThat(testRunRepository.existsByJobIdAndRunningSlotIsNotNull(jobId)).isTrue();
        assertThat(testRunRepository.findIdsByStatusIn(List.of(TestRunStatus.QUEUED, TestRunStatus.RUNNING)))
                .containsExactly(run.getId());

        run.fail(NOW);
        testRunRepository.flush();

        assertThat(testRunRepository.existsByJobIdAndRunningSlotIsNotNull(jobId)).isFalse();
        TestRun next = testRunRepository.saveAndFlush(newRun(List.of()));
        assertThat(testRunRepository.findTopByJobIdOrderByIdDesc(jobId)).get()
                .extracting(TestRun::getId).isEqualTo(next.getId());
    }

    private TestRun newRun(List<TestRun.QuestionSnapshot> snapshot) {
        return TestRun.builder()
                .jobId(jobId).knowledgeVersionId(versionId).settingId(settingId).questionRevision(1)
                .questionSetSnapshot(snapshot).failedPages(0).totalPages(3).now(NOW)
                .build();
    }

    private Long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
