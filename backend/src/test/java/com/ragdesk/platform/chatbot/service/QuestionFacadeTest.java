package com.ragdesk.platform.chatbot.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;

import com.ragdesk.platform.chatbot.widget.AiConcurrencyLimiter;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.ChatbotErrorCode;
import com.ragdesk.platform.chatbot.dto.QuestionRequest;
import com.ragdesk.platform.chatbot.dto.QuestionResponse;
import com.ragdesk.platform.chatbot.widget.WidgetErrorCode;
import com.ragdesk.platform.chatbot.widget.WidgetRateLimiter;
import com.ragdesk.platform.chatbot.widget.WidgetTokenService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.error.ErrorCode;
import com.ragdesk.platform.knowledge.service.QuestionRewriter;
import com.ragdesk.platform.knowledge.service.QuestionRewriter.Turn;
import com.ragdesk.platform.knowledge.service.RagAnswerService;
import com.ragdesk.platform.knowledge.service.RagAnswerService.Citation;
import com.ragdesk.platform.knowledge.service.RagAnswerService.RagAnswer;
import com.ragdesk.platform.statistics.entity.QuestionOutcome.Outcome;
import com.ragdesk.platform.token.service.TokenGrantService;
import com.ragdesk.platform.token.service.TokenReservationService;
import com.ragdesk.platform.token.service.TokenReservationService.Settlement;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

// 방문자 질문 전체 흐름 (#49): 예약 → 답변 → 정산 → 결과 기록. Docker 필요, 트랜잭션은 실제로 커밋
// 위젯 토큰·빈도 제한·토큰·챗봇·결과 기록은 진짜, RAG 답변만 가짜 (검색·LLM은 RagAnswerService 쪽 테스트 몫)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class QuestionFacadeTest {

    private static final String ORIGIN = "https://shop.example:443";

    @Autowired QuestionFacade questionFacade;
    @Autowired ChatbotService chatbotService;
    @Autowired TokenGrantService tokenGrantService;
    @Autowired TokenReservationService tokenReservationService;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    @Autowired WidgetTokenService widgetTokenService;
    @Autowired WidgetRateLimiter widgetRateLimiter;
    @MockitoBean RagAnswerService ragAnswerService;
    @MockitoBean QuestionRewriter questionRewriter;
    @MockitoSpyBean AiConcurrencyLimiter aiConcurrencyLimiter;

    private static final List<Turn> CONTEXT = List.of(new Turn("반품 기간이 어떻게 되나요?", "7일 이내입니다."));

    // 빈도 제한은 메모리에서 테스트끼리 이어지므로 테스트마다 다른 토큰·IP를 씀
    private String auth;
    private String ip;

    private TransactionTemplate transaction;
    private Long botId;
    private String publicId;
    private Long versionId;
    private Long settingId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')",
                    "https://accounts.google.com", UUID.randomUUID().toString(), "visitor-test@example.com");
            Long memberId = lastId();
            jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
            Long workspaceId = lastId();
            botId = chatbotService.createCandidateBot(workspaceId);
            jdbc.update("INSERT INTO support_rooms (workspace_id, bot_id, type, status, last_activity_at) VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))",
                    workspaceId, botId);
            jdbc.update("INSERT INTO production_jobs (room_id, bot_id, kind, status) VALUES (LAST_INSERT_ID(), ?, 'INITIAL', 'INSPECTION')", botId);
            Long jobId = lastId();
            jdbc.update("""
                    INSERT INTO submissions (job_id, version, object_key, filename, size_bytes, page_count,
                                             sha256, site_name, contact_text, submitted_by)
                    VALUES (?, 1, ?, 'guide.pdf', 1000, 10, ?, '테스트 상점', '010-0000-0000', ?)
                    """, jobId, UUID.randomUUID().toString(), new byte[32], memberId);
            jdbc.update("""
                    INSERT INTO knowledge_versions (bot_id, submission_id, version, status, embedding_model, dimension, chunk_config)
                    VALUES (?, LAST_INSERT_ID(), 1, 'READY', 'test-model', 4, '{}')
                    """, botId);
            versionId = lastId();
            jdbc.update("""
                    INSERT INTO bot_settings (bot_id, revision, bot_name, site_name, contact_text, welcome, color, retrieval_config)
                    VALUES (?, 1, '상담봇', '테스트 상점', '010-0000-0000', '안녕하세요', '#2563EB', '{}')
                    """, botId);
            settingId = lastId();
            chatbotService.activateVersion(botId, versionId, settingId); // 최초 승인 상태
            publicId = jdbc.queryForObject("SELECT public_id FROM bots WHERE id = ?", String.class, botId);
            jdbc.update("INSERT INTO bot_origins (bot_id, origin) VALUES (?, ?)", botId, ORIGIN);
        });
        auth = "Bearer " + widgetTokenService.issue(botId, publicId, ORIGIN).token();
        ip = "198.51.100." + (botId % 250);
    }

    @Test
    void 정상_답변은_1개_차감하고_ANSWERED를_기록한다() {
        grantBasic();
        answerWith(new RagAnswer(RagAnswerService.Outcome.ANSWERED, "3일 걸립니다.", List.of(new Citation(1L, 3, 3)), null));

        QuestionResponse response = ask("key-1", "  배송은 얼마나 걸려?  ");

        assertThat(response).isEqualTo(new QuestionResponse(Outcome.ANSWERED, "3일 걸립니다.", 1, null, null));
        verify(ragAnswerService).answer(versionId, settingId, "배송은 얼마나 걸려?"); // 앞뒤 공백 제거
        assertThat(walletAvailable()).isEqualTo(99);
        assertThat(outcomes()).containsExactly("ANSWERED");
    }

    @Test
    void 근거_부족은_차감_없이_문의처를_준다() {
        grantBasic();
        answerWith(new RagAnswer(RagAnswerService.Outcome.FALLBACK, null, List.of(), RagAnswerService.INSUFFICIENT_EVIDENCE));

        QuestionResponse response = ask("key-1", "오늘 날씨 어때?");

        assertThat(response).isEqualTo(new QuestionResponse(Outcome.FALLBACK, null, 0, "010-0000-0000", null));
        assertThat(walletAvailable()).isEqualTo(100);
        assertThat(outcomes()).containsExactly("FALLBACK");
    }

    @Test
    void AI_오류는_차감_없이_ERROR() {
        grantBasic();
        answerWith(new RagAnswer(RagAnswerService.Outcome.ERROR, null, List.of(), RagAnswerService.LLM_ERROR));

        assertThat(ask("key-1", "질문").outcome()).isEqualTo(Outcome.ERROR);
        assertThat(walletAvailable()).isEqualTo(100);
        assertThat(outcomes()).containsExactly("ERROR");
    }

    @Test
    void 답변_중_예상_못한_예외도_예약을_돌려주고_ERROR() {
        grantBasic();
        given(ragAnswerService.answer(anyLong(), anyLong(), anyString())).willThrow(new IllegalStateException("버그"));

        assertThat(ask("key-1", "질문").outcome()).isEqualTo(Outcome.ERROR);
        assertThat(walletAvailable()).isEqualTo(100);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM token_reservations WHERE bot_id = ? AND status = 'RESERVED'",
                Integer.class, botId)).isZero();
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void 답변_실패_로그에_질문_원문이_남지_않는다(CapturedOutput output) {
        grantBasic();
        given(ragAnswerService.answer(anyLong(), anyLong(), anyString())).willThrow(new IllegalStateException("비밀 질문 원문"));

        ask("key-1", "비밀 질문 원문");

        assertThat(output.getAll()).contains("방문자 질문 답변 실패").doesNotContain("비밀 질문 원문"); // SEC-11
    }

    @Test
    void 잔액이_없으면_AI를_부르지_않고_INSUFFICIENT_TOKEN을_기록한다() {
        QuestionResponse response = ask("key-1", "질문");

        assertThat(response).isEqualTo(new QuestionResponse(Outcome.INSUFFICIENT_TOKEN, null, 0, "010-0000-0000", null));
        assertThat(outcomes()).containsExactly("INSUFFICIENT_TOKEN");
        verifyNoInteractions(ragAnswerService);
    }

    @Test
    void 같은_requestKey를_다시_보내면_409이고_다시_차감하지_않는다() {
        grantBasic();
        answerWith(new RagAnswer(RagAnswerService.Outcome.ANSWERED, "답", List.of(), null));
        ask("key-1", "질문");

        assertError(() -> ask("key-1", "질문"), ChatbotErrorCode.QUESTION_ALREADY_PROCESSED);
        assertThat(walletAvailable()).isEqualTo(99);
        assertThat(outcomes()).containsExactly("ANSWERED");
        verify(ragAnswerService, times(1)).answer(anyLong(), anyLong(), anyString());
    }

    @Test
    void 답변이_늦어_예약이_이미_회수됐으면_ERROR로_기록하고_답변은_버린다() {
        grantBasic();
        // 답변을 만드는 동안 만료 회수가 먼저 예약을 돌려준 상황
        given(ragAnswerService.answer(anyLong(), anyLong(), anyString())).willAnswer(inv -> {
            transaction.executeWithoutResult(status -> {
                chatbotService.lockBot(botId);
                Long reservationId = jdbc.queryForObject("SELECT id FROM token_reservations WHERE bot_id = ?", Long.class, botId);
                tokenReservationService.settle(reservationId, Settlement.RETURN);
            });
            return new RagAnswer(RagAnswerService.Outcome.ANSWERED, "늦은 답", List.of(), null);
        });

        QuestionResponse response = ask("key-1", "질문");

        assertThat(response.outcome()).isEqualTo(Outcome.ERROR);
        assertThat(response.answer()).isNull();
        assertThat(walletAvailable()).isEqualTo(100);
        assertThat(outcomes()).containsExactly("ERROR");
    }

    @Test
    void 빈_질문이나_500자_초과는_400이고_기록하지_않는다() {
        grantBasic();

        assertError(() -> ask("key-1", "   "), CommonErrorCode.VALIDATION_FAILED);
        assertError(() -> ask("key-2", "가".repeat(501)), CommonErrorCode.VALIDATION_FAILED);
        assertError(() -> ask(null, "질문"), CommonErrorCode.VALIDATION_FAILED);
        assertThat(outcomes()).isEmpty();
        verifyNoInteractions(ragAnswerService);
    }

    @Test
    void 빈도_초과는_기록하지_않는다() {
        grantBasic();
        String tokenId = widgetTokenService.verify(publicId, auth).tokenId();
        for (int i = 0; i < 10; i++) {
            widgetRateLimiter.checkQuestion(tokenId, ip); // 토큰당 1분 10회를 미리 다 씀
        }

        assertError(() -> ask("key-1", "질문"), CommonErrorCode.RATE_LIMITED);
        assertThat(outcomes()).isEmpty();
        assertThat(walletAvailable()).isEqualTo(100);
    }

    @Test
    void 챗봇이_꺼져_있으면_BOT_UNAVAILABLE이고_기록하지_않는다() {
        grantBasic();
        jdbc.update("UPDATE bots SET manual_enabled = FALSE WHERE id = ?", botId);

        assertError(() -> ask("key-1", "질문"), WidgetErrorCode.BOT_UNAVAILABLE);
        assertThat(outcomes()).isEmpty();
        verifyNoInteractions(ragAnswerService);
    }

    // ---- 멀티 턴 (#81) ----

    @Test
    void 맥락이_없거나_비어_있으면_재구성하지_않는다() {
        grantBasic();
        answerWith(new RagAnswer(RagAnswerService.Outcome.ANSWERED, "답", List.of(), null));

        ask("key-1", "질문");
        ask("key-2", "질문", List.of());

        verifyNoInteractions(questionRewriter);
        verify(ragAnswerService, times(2)).answer(versionId, settingId, "질문");
    }

    @Test
    void 맥락이_있으면_재구성한_질문으로_답한다() {
        grantBasic();
        given(questionRewriter.rewrite(CONTEXT, "그럼 교환은요?")).willReturn("교환 기간이 어떻게 되나요?");
        answerWith(new RagAnswer(RagAnswerService.Outcome.ANSWERED, "14일 이내입니다.", List.of(), null));

        QuestionResponse response = ask("key-1", "그럼 교환은요?", CONTEXT);

        assertThat(response.answer()).isEqualTo("14일 이내입니다.");
        verify(ragAnswerService, times(1)).answer(versionId, settingId, "교환 기간이 어떻게 되나요?");
        assertThat(walletAvailable()).isEqualTo(99); // AI를 두 번 불러도 차감은 1개
        assertThat(outcomes()).containsExactly("ANSWERED");
    }

    // RAG-D03
    @Test
    void 재구성이_실패하면_검색하지_않고_차감_없이_ERROR() {
        grantBasic();
        given(questionRewriter.rewrite(CONTEXT, "그럼 교환은요?")).willThrow(new IllegalStateException("timeout"));

        QuestionResponse response = ask("key-1", "그럼 교환은요?", CONTEXT);

        assertThat(response.outcome()).isEqualTo(Outcome.ERROR);
        verifyNoInteractions(ragAnswerService);
        assertThat(walletAvailable()).isEqualTo(100);
        assertThat(outcomes()).containsExactly("ERROR");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM token_reservations WHERE bot_id = ? AND status = 'RESERVED'",
                Integer.class, botId)).isZero();
    }

    @Test
    void 맥락_5쌍과_최대_길이는_받는다() {
        grantBasic();
        List<Turn> max = Collections.nCopies(5, new Turn("가".repeat(500), "나".repeat(4000)));
        given(questionRewriter.rewrite(max, "질문")).willReturn("질문");
        answerWith(new RagAnswer(RagAnswerService.Outcome.ANSWERED, "답", List.of(), null));

        assertThat(ask("key-1", "질문", max).outcome()).isEqualTo(Outcome.ANSWERED);
    }

    @Test
    void 맥락_형식이_잘못되면_400이고_예약도_기록도_없다() {
        grantBasic();
        Turn ok = new Turn("질문", "답");
        List<List<Turn>> invalid = List.of(
                Collections.nCopies(6, ok),
                Arrays.asList(ok, null),
                List.of(new Turn(null, "답")),
                List.of(new Turn("  ", "답")),
                List.of(new Turn("가".repeat(501), "답")),
                List.of(new Turn("질문", null)),
                List.of(new Turn("질문", "  ")),
                List.of(new Turn("질문", "나".repeat(4001))));

        for (List<Turn> context : invalid) {
            assertError(() -> ask("key-1", "질문", context), CommonErrorCode.VALIDATION_FAILED);
        }
        verifyNoInteractions(questionRewriter, ragAnswerService);
        assertThat(outcomes()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM token_reservations WHERE bot_id = ?", Integer.class, botId)).isZero();
    }

    @Test
    void 잔액이_없으면_맥락이_있어도_재구성하지_않는다() {
        assertThat(ask("key-1", "그럼 교환은요?", CONTEXT).outcome()).isEqualTo(Outcome.INSUFFICIENT_TOKEN);
        verifyNoInteractions(questionRewriter, ragAnswerService);
    }

    @Test
    void 동시_처리_자리가_없으면_429이고_예약_기록_AI_호출이_없다() {
        grantBasic();
        doReturn(false).when(aiConcurrencyLimiter).tryAcquire();

        assertError(() -> ask("key-1", "질문"), WidgetErrorCode.AI_CONCURRENCY_LIMIT);
        assertThat(walletAvailable()).isEqualTo(100);
        assertThat(outcomes()).isEmpty(); // 사전 제한은 집계 제외
        verifyNoInteractions(ragAnswerService);
        verify(aiConcurrencyLimiter, never()).release(); // 잡지 않은 자리는 돌려주지 않음
    }

    @Test
    void 정산까지_끝나면_자리를_돌려주고_도중_예외에도_돌려준다() {
        grantBasic();
        answerWith(new RagAnswer(RagAnswerService.Outcome.ANSWERED, "답", List.of(), null));

        ask("key-1", "질문");
        assertError(() -> ask("key-1", "질문"), ChatbotErrorCode.QUESTION_ALREADY_PROCESSED); // TX1에서 예외

        verify(aiConcurrencyLimiter, times(2)).tryAcquire();
        verify(aiConcurrencyLimiter, times(2)).release();
    }

    @Test
    void 잔액이_없으면_자리를_잡지_않고_INSUFFICIENT_TOKEN을_기록한다() {
        doReturn(false).when(aiConcurrencyLimiter).tryAcquire(); // 꽉 차 있어도 부족 안내는 받음

        assertThat(ask("key-1", "질문").outcome()).isEqualTo(Outcome.INSUFFICIENT_TOKEN);
        assertThat(outcomes()).containsExactly("INSUFFICIENT_TOKEN");
        verify(aiConcurrencyLimiter, never()).tryAcquire();
    }

    private QuestionResponse ask(String requestKey, String question) {
        return questionFacade.ask(publicId, auth, ip, new QuestionRequest(requestKey, question, null));
    }

    private QuestionResponse ask(String requestKey, String question, List<Turn> context) {
        return questionFacade.ask(publicId, auth, ip, new QuestionRequest(requestKey, question, context));
    }

    private void answerWith(RagAnswer answer) {
        given(ragAnswerService.answer(any(), any(), anyString())).willReturn(answer);
    }

    private void grantBasic() {
        transaction.executeWithoutResult(status -> {
            chatbotService.lockBot(botId);
            tokenGrantService.grantBasic(botId);
        });
    }

    private static void assertError(Runnable call, ErrorCode expected) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    private long walletAvailable() {
        return jdbc.queryForObject("SELECT available FROM token_wallets WHERE bot_id = ?", Long.class, botId);
    }

    private List<String> outcomes() {
        return jdbc.queryForList("SELECT outcome FROM question_outcomes WHERE bot_id = ? ORDER BY id", String.class, botId);
    }

    private Long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
