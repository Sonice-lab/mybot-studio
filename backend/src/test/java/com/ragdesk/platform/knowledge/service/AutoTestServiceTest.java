package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.knowledge.entity.TestReasonCode;
import com.ragdesk.platform.knowledge.entity.TestRun;
import com.ragdesk.platform.knowledge.entity.TestRunStatus;
import com.ragdesk.platform.knowledge.repository.GenerationRunRepository;
import com.ragdesk.platform.knowledge.repository.TestResultRepository;
import com.ragdesk.platform.knowledge.repository.TestRunRepository;
import com.ragdesk.platform.knowledge.service.HybridRetriever.RetrievedChunk;
import com.ragdesk.platform.knowledge.service.HybridRetriever.SearchResult;
import java.util.List;
import java.util.UUID;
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

// 자동 테스트 1회 전체 흐름 (#45): 시작 → 질문별 검색·판정 → 저장 → 작업 상태. Docker 필요
// 검색은 가짜(질문 글로 결과를 정함), 트랜잭션은 실제로 커밋 (짧은 트랜잭션 여러 개라서)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class AutoTestServiceTest {

    private static final String OUTSIDE_TEXT = "오늘 날씨 어때?";

    @Autowired AutoTestService autoTestService;
    @Autowired GenerationService generationService;
    @Autowired GenerationRunRepository generationRunRepository;
    @Autowired TestRunRepository testRunRepository;
    @Autowired TestResultRepository testResultRepository;
    @Autowired ChatbotService chatbotService;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    @MockitoBean HybridRetriever hybridRetriever;
    // 준비 단계 커밋 때 실제 생성 실행이 끼어들지 않게
    @MockitoBean GenerationDispatcher generationDispatcher;

    private TransactionTemplate transaction;
    private Long memberId;
    private Long jobId;
    private Long submissionId;
    private Long versionId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')",
                    "https://accounts.google.com", UUID.randomUUID().toString(), "autotest@example.com");
            memberId = lastId();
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
                    VALUES (?, 1, ?, 'guide.pdf', 1000, 10, ?, '테스트 상점', '010-0000-0000', ?)
                    """,
                    jobId, UUID.randomUUID().toString(), new byte[32], memberId);
            submissionId = lastId();
            Long runId = generationService.enqueueGeneration(jobId, botId, submissionId);
            versionId = generationRunRepository.findById(runId).orElseThrow().getKnowledgeVersionId();
            // 생성이 성공한 직후 상태
            jdbc.update("UPDATE production_jobs SET status = 'TESTING', current_submission_id = ? WHERE id = ?",
                    submissionId, jobId);
        });
    }

    @Test
    void 기준을_모두_넘으면_합격이고_작업은_검수로_간다() {
        readyQuestions();
        // 고객 질문은 기대 페이지 3쪽을 찾고, 범위 밖 질문은 근거 부족으로 거절
        searchReturns(new SearchResult(List.of(chunk(3)), true));

        autoTestService.run(jobId, versionId);

        TestRun run = testRunRepository.findTopByJobIdOrderByIdDesc(jobId).orElseThrow();
        assertThat(run.getStatus()).isEqualTo(TestRunStatus.SUCCEEDED);
        assertThat(run.getPassed()).isTrue();
        assertThat(run.getCustomerPass()).isEqualTo(5);
        assertThat(run.getOutsidePass()).isEqualTo(2);
        assertThat(run.getRunningSlot()).isNull();
        assertThat(run.getQuestionSetSnapshot()).hasSize(7);
        assertThat(testResultRepository.findByTestRunIdOrderByIdAsc(run.getId())).hasSize(7);
        assertThat(jobStatus()).isEqualTo("INSPECTION");
        // 후보 설정이 없어서 기본 설정을 만들고 작업 후보로 지정, 실행도 같은 설정
        Long candidate = jdbc.queryForObject("SELECT candidate_setting_id FROM production_jobs WHERE id = ?", Long.class, jobId);
        assertThat(candidate).isNotNull().isEqualTo(run.getSettingId());
    }

    @Test
    void 기준_미달이면_불합격이고_작업은_테스트_실패() {
        readyQuestions();
        // 고객 질문이 엉뚱한 7쪽만 찾음
        searchReturns(new SearchResult(List.of(chunk(7)), true));

        autoTestService.run(jobId, versionId);

        TestRun run = testRunRepository.findTopByJobIdOrderByIdDesc(jobId).orElseThrow();
        assertThat(run.getStatus()).isEqualTo(TestRunStatus.SUCCEEDED);
        assertThat(run.getPassed()).isFalse();
        assertThat(run.getCustomerPass()).isZero();
        assertThat(jobStatus()).isEqualTo("TEST_FAILED");
    }

    // 운영자가 기대 페이지를 아직 안 적음 → 실행을 만들지 않고 작업만 TEST_FAILED (재테스트 대기)
    @Test
    void 질문이_준비되지_않으면_실행_없이_테스트_실패() {
        insertQuestions(null);

        autoTestService.run(jobId, versionId);

        assertThat(testRunRepository.findTopByJobIdOrderByIdDesc(jobId)).isEmpty();
        assertThat(jobStatus()).isEqualTo("TEST_FAILED");
    }

    // 검색 장애는 품질 불합격과 구분: 실행 자체가 FAILED, 합격 여부 없음
    @Test
    void 검색_오류면_실행이_실패하고_작업은_테스트_실패() {
        readyQuestions();
        when(hybridRetriever.search(any(), any(), anyString())).thenThrow(new IllegalStateException("임베딩 장애"));

        autoTestService.run(jobId, versionId);

        TestRun run = testRunRepository.findTopByJobIdOrderByIdDesc(jobId).orElseThrow();
        assertThat(run.getStatus()).isEqualTo(TestRunStatus.FAILED);
        assertThat(run.getPassed()).isNull();
        assertThat(run.getRunningSlot()).isNull();
        assertThat(testResultRepository.findByTestRunIdOrderByIdAsc(run.getId()))
                .extracting(r -> r.getReasonCode()).containsExactly(TestReasonCode.SEARCH_ERROR);
        assertThat(jobStatus()).isEqualTo("TEST_FAILED");
    }

    private void readyQuestions() {
        insertQuestions("[3]");
    }

    // 고객 질문 5개(기대 페이지 expectedPages) + 범위 밖 질문 2개
    private void insertQuestions(String expectedPages) {
        for (int i = 1; i <= 5; i++) {
            jdbc.update("INSERT INTO test_questions (submission_id, text, author_id, kind, expected_pages) VALUES (?, ?, ?, 'CUSTOMER', ?)",
                    submissionId, "고객 질문 " + i, memberId, expectedPages);
        }
        for (int i = 1; i <= 2; i++) {
            jdbc.update("INSERT INTO test_questions (submission_id, text, author_id, kind) VALUES (?, ?, ?, 'OUTSIDE')",
                    submissionId, OUTSIDE_TEXT + i, memberId);
        }
    }

    // 고객 질문엔 customerResult, 범위 밖 질문엔 근거 부족(FALLBACK)
    private void searchReturns(SearchResult customerResult) {
        when(hybridRetriever.search(any(), any(), anyString())).thenAnswer(inv ->
                ((String) inv.getArgument(2)).startsWith(OUTSIDE_TEXT)
                        ? new SearchResult(List.of(), false)
                        : customerResult);
    }

    private static RetrievedChunk chunk(int page) {
        return new RetrievedChunk(1L, "", "", page, page, 0.03);
    }

    private String jobStatus() {
        return jdbc.queryForObject("SELECT status FROM production_jobs WHERE id = ?", String.class, jobId);
    }

    private Long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
