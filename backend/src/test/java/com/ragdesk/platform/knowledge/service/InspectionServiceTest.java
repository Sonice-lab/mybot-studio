package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.dto.InspectionAnswerView;
import com.ragdesk.platform.knowledge.entity.TestRun;
import com.ragdesk.platform.knowledge.repository.GenerationRunRepository;
import com.ragdesk.platform.knowledge.repository.TestRunRepository;
import com.ragdesk.platform.knowledge.service.RagAnswerService.Citation;
import com.ragdesk.platform.knowledge.service.RagAnswerService.Outcome;
import com.ragdesk.platform.knowledge.service.RagAnswerService.RagAnswer;
import com.ragdesk.platform.support.error.SupportErrorCode;
import java.time.Instant;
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

// 검수 질문 (#46, API-05-07): 담당 확인·검수 대상 고르기·출처 붙이기. Docker 필요
// RAG 답변은 가짜 (검색·LLM은 RagAnswerServiceTest 쪽 몫)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class InspectionServiceTest {

    @Autowired InspectionService inspectionService;
    @Autowired GenerationService generationService;
    @Autowired GenerationRunRepository generationRunRepository;
    @Autowired TestRunRepository testRunRepository;
    @Autowired ChatbotService chatbotService;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    @MockitoBean RagAnswerService ragAnswerService;
    // 준비 단계 커밋 때 실제 생성 실행이 끼어들지 않게
    @MockitoBean GenerationDispatcher generationDispatcher;

    private TransactionTemplate transaction;
    private Long botId;
    private Long jobId;
    private Long versionId;
    private Long settingId;
    private Long chunkId;
    private Long adminId;
    private Long otherAdminId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            Long memberId = insertMember("CLIENT");
            jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
            Long workspaceId = lastId();
            botId = chatbotService.createCandidateBot(workspaceId);
            jdbc.update("INSERT INTO support_rooms (workspace_id, bot_id, type, status, last_activity_at) VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))",
                    workspaceId, botId);
            Long roomId = lastId();
            jdbc.update("INSERT INTO production_jobs (room_id, bot_id, kind, status) VALUES (?, ?, 'INITIAL', 'PAID')", roomId, botId);
            jobId = lastId();
            jdbc.update("""
                    INSERT INTO submissions (job_id, version, object_key, filename, size_bytes, page_count,
                                             sha256, site_name, contact_text, submitted_by)
                    VALUES (?, 1, ?, 'guide.pdf', 1000, 10, ?, '테스트 상점', '010-0000-0000', ?)
                    """, jobId, UUID.randomUUID().toString(), new byte[32], memberId);
            Long submissionId = lastId();
            Long generationRunId = generationService.enqueueGeneration(jobId, botId, submissionId);
            versionId = generationRunRepository.findById(generationRunId).orElseThrow().getKnowledgeVersionId();
            jdbc.update("""
                    INSERT INTO bot_settings (bot_id, revision, bot_name, site_name, contact_text, welcome, color, retrieval_config)
                    VALUES (?, 1, '상담봇', '테스트 상점', '010-0000-0000', '안녕하세요', '#2563EB', '{}')
                    """, botId);
            settingId = lastId();
            jdbc.update("""
                    INSERT INTO chunks (knowledge_version_id, ordinal, page_start, page_end, heading_path, content, embedding)
                    VALUES (?, 0, 3, 4, '배송 > 기간', ?, ?)
                    """, versionId, "가".repeat(250), new byte[4]);
            chunkId = lastId();
            // 자동 테스트를 통과해 검수로 온 상태
            jdbc.update("UPDATE production_jobs SET status = 'INSPECTION', current_submission_id = ?, candidate_setting_id = ? WHERE id = ?",
                    submissionId, settingId, jobId);
            adminId = insertMember("ADMIN");
            otherAdminId = insertMember("ADMIN");
        });
    }

    @Test
    void 통과한_후보로_답하고_출처에_제목과_본문_앞부분을_붙인다() {
        saveTestRun(true);
        given(ragAnswerService.answer(versionId, settingId, "배송은 얼마나 걸려?"))
                .willReturn(new RagAnswer(Outcome.ANSWERED, "3일 걸립니다.", List.of(new Citation(chunkId, 3, 4)), null));

        InspectionAnswerView view = inspectionService.ask(admin(adminId), jobId, "  배송은 얼마나 걸려?  ");

        assertThat(view.outcome()).isEqualTo(Outcome.ANSWERED);
        assertThat(view.answer()).isEqualTo("3일 걸립니다.");
        assertThat(view.sources()).singleElement().satisfies(source -> {
            assertThat(source.chunkId()).isEqualTo(String.valueOf(chunkId));
            assertThat(source.page()).isEqualTo(3);
            assertThat(source.title()).isEqualTo("배송 > 기간");
            assertThat(source.excerpt()).hasSize(201).endsWith("…");
        });
        // 처음 조작한 운영자가 담당이 됨
        assertThat(jdbc.queryForObject("SELECT assigned_admin_id FROM support_rooms WHERE bot_id = ?", Long.class, botId))
                .isEqualTo(adminId);
    }

    @Test
    void 거절_답변은_사유만_있고_출처는_비어_있다() {
        saveTestRun(true);
        given(ragAnswerService.answer(eq(versionId), eq(settingId), anyString()))
                .willReturn(new RagAnswer(Outcome.FALLBACK, null, List.of(), RagAnswerService.INSUFFICIENT_EVIDENCE));

        InspectionAnswerView view = inspectionService.ask(admin(adminId), jobId, "오늘 날씨 어때?");

        assertThat(view.outcome()).isEqualTo(Outcome.FALLBACK);
        assertThat(view.reason()).isEqualTo(RagAnswerService.INSUFFICIENT_EVIDENCE);
        assertThat(view.sources()).isEmpty();
    }

    @Test
    void 고객_토큰은_건드리지_않는다() {
        saveTestRun(true);
        given(ragAnswerService.answer(anyLong(), anyLong(), anyString()))
                .willReturn(new RagAnswer(Outcome.ANSWERED, "답", List.of(), null));

        inspectionService.ask(admin(adminId), jobId, "질문");

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM token_ledger l JOIN token_wallets w ON w.id = l.wallet_id WHERE w.bot_id = ?",
                Integer.class, botId)).isZero();
    }

    @Test
    void 다른_운영자가_담당이면_거절하고_답변을_만들지_않는다() {
        saveTestRun(true);
        jdbc.update("UPDATE support_rooms SET assigned_admin_id = ? WHERE bot_id = ?", otherAdminId, botId);

        assertThatThrownBy(() -> inspectionService.ask(admin(adminId), jobId, "질문"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(SupportErrorCode.ROOM_ASSIGNED_TO_OTHER));
        verifyNoInteractions(ragAnswerService);
    }

    @Test
    void 검수_단계가_아니면_409() {
        saveTestRun(true);
        jdbc.update("UPDATE production_jobs SET status = 'TEST_FAILED' WHERE id = ?", jobId);

        assertThatThrownBy(() -> inspectionService.ask(admin(adminId), jobId, "질문"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.INVALID_STATE));
        verifyNoInteractions(ragAnswerService);
    }

    @Test
    void 최신_테스트가_불합격이면_409() {
        saveTestRun(false);

        assertThatThrownBy(() -> inspectionService.ask(admin(adminId), jobId, "질문"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.INVALID_STATE));
        verifyNoInteractions(ragAnswerService);
    }

    @Test
    void 없는_작업이면_404() {
        assertThatThrownBy(() -> inspectionService.ask(admin(adminId), Long.MAX_VALUE, "질문"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    private void saveTestRun(boolean passed) {
        Instant now = Instant.now();
        TestRun run = TestRun.builder()
                .jobId(jobId).knowledgeVersionId(versionId).settingId(settingId)
                .questionRevision(0).questionSetSnapshot(List.of())
                .failedPages(0).totalPages(10).now(now)
                .build();
        run.start(now);
        run.complete(5, passed ? 5 : 0, 2, passed, now);
        testRunRepository.save(run);
    }

    private LoginUser admin(Long id) {
        return new LoginUser(id, Role.ADMIN);
    }

    private Long insertMember(String role) {
        jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
                "https://accounts.google.com", UUID.randomUUID().toString(), role.toLowerCase() + "@example.com", role);
        return lastId();
    }

    private Long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
