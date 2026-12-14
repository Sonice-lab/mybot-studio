package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.ArgumentMatchers.anyLong;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.application.service.SubmissionSourceService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.entity.GenerationRun;
import com.ragdesk.platform.knowledge.entity.GenerationRunStatus;
import com.ragdesk.platform.knowledge.entity.KnowledgeVersion;
import com.ragdesk.platform.knowledge.entity.KnowledgeVersionStatus;
import com.ragdesk.platform.knowledge.pdf.PageText;
import com.ragdesk.platform.knowledge.pdf.PdfExtractionException;
import com.ragdesk.platform.knowledge.pdf.PdfTextExtractor;
import com.ragdesk.platform.knowledge.repository.ChunkRepository;
import com.ragdesk.platform.knowledge.repository.GenerationRunRepository;
import com.ragdesk.platform.knowledge.repository.KnowledgeVersionRepository;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Transactional;

// 생성 실행 흐름 (#42 GenerationWorker). PDF 추출기(#35)는 가짜(Mock)로 대신함. Docker 필요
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

    @Autowired
    private ChunkRepository chunkRepository;

    @MockitoBean
    private PdfTextExtractor pdfTextExtractor;

    // 평소엔 진짜 구현(submissions 행에서 object_key 조회), 한 테스트에서만 "없음"을 흉내 냄
    @MockitoSpyBean
    private SubmissionSourceService submissionSourceService;

    private Long runId;
    private String objectKey;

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
                jobId, objectKey = UUID.randomUUID().toString(), new byte[32], memberId);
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

    // 제출본의 object_key로 추출기를 부르고, 받은 페이지로 다음 단계(청킹)까지 진행
    @Test
    void 제출본_PDF를_추출해_생성을_끝낸다() {
        given(pdfTextExtractor.extract(objectKey)).willReturn(List.of(
                new PageText(1, "제1조 (목적) 이 약관은 서비스 조건을 정한다.", false)));

        generationWorker.run(runId);

        GenerationRun run = reloadRun();
        assertThat(run.getStatus()).isEqualTo(GenerationRunStatus.SUCCEEDED);
        // 청킹 → 임베딩(Fake) → chunks 저장까지 이어짐
        assertThat(chunkRepository.findVectors(run.getKnowledgeVersionId())).isNotEmpty();
    }

    @Test
    void 원본_제출본을_못_찾으면_SOURCE_NOT_FOUND로_실패한다() {
        willThrow(new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND))
                .given(submissionSourceService).findObjectKey(anyLong());

        generationWorker.run(runId);

        assertFailedWith(GenerationWorker.SOURCE_NOT_FOUND);
    }

    // 문서를 못 읽으면 #35 사유 이름이 그대로 실패 코드로 남음
    @ParameterizedTest
    @EnumSource(PdfExtractionException.Reason.class)
    void PDF_추출_실패_사유가_실패_코드로_기록된다(PdfExtractionException.Reason reason) {
        given(pdfTextExtractor.extract(objectKey)).willThrow(new PdfExtractionException(reason, "추출 실패"));

        generationWorker.run(runId);

        assertFailedWith(reason.name());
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
