package com.ragdesk.platform.chatbot.service;

import com.ragdesk.platform.chatbot.ChatbotErrorCode;
import com.ragdesk.platform.chatbot.dto.QuestionRequest;
import com.ragdesk.platform.chatbot.dto.QuestionResponse;
import com.ragdesk.platform.chatbot.dto.QuestionSnapshot;
import com.ragdesk.platform.chatbot.dto.WidgetBotView;
import com.ragdesk.platform.chatbot.widget.WidgetErrorCode;
import com.ragdesk.platform.chatbot.widget.WidgetRateLimiter;
import com.ragdesk.platform.chatbot.widget.WidgetTokenVerifier;
import com.ragdesk.platform.chatbot.widget.WidgetTokenVerifier.WidgetSession;
import com.ragdesk.platform.chatbot.widget.AiConcurrencyLimiter;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.service.QuestionRewriter;
import com.ragdesk.platform.knowledge.service.QuestionRewriter.Turn;
import com.ragdesk.platform.knowledge.service.RagAnswerService;
import com.ragdesk.platform.knowledge.service.RagAnswerService.RagAnswer;
import com.ragdesk.platform.statistics.entity.QuestionOutcome.Outcome;
import com.ragdesk.platform.statistics.service.QuestionOutcomeService;
import com.ragdesk.platform.token.service.TokenReservationService;
import com.ragdesk.platform.token.service.TokenReservationService.ReserveResult;
import com.ragdesk.platform.token.service.TokenReservationService.Settlement;
import com.ragdesk.platform.token.service.TokenWalletQueryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

// 방문자 질문 (#49, API-06-14, 상세설계 9장). 트랜잭션 밖 오케스트레이터 — 이전 대화가 있으면 ③에서 질문을 먼저 재구성 (#81)
//   ① 트랜잭션 밖: 토큰·도메인 → 입력 → 운영 상태 → 빈도 → 잔액 미리 확인 → 동시 슬롯 (#68) (여기서 거절되면 차감·기록 없음)
//   ② TX1: 챗봇 잠금 → 활성 값 고정 → 재요청 확인 → 토큰 예약 (부족이면 INSUFFICIENT_TOKEN 기록하고 끝)
//   ③ 트랜잭션 밖: 검색·AI 답변 (잠금을 잡은 채 AI를 기다리지 않음)
//   ④ TX2: 첫 줄 챗봇 잠금 → 정산(정상 답변만 차감) → 결과 1건 기록
// 질문·답변 원문은 DB·로그에 남기지 않음 (SEC-11)
@Slf4j
@Service
@RequiredArgsConstructor
public class QuestionFacade {

    private static final int QUESTION_MAX_LENGTH = 500;
    private static final int CONTEXT_MAX_TURNS = 5;
    private static final int CONTEXT_ANSWER_MAX_LENGTH = 4000; // 상세설계 9장
    private static final int REQUEST_KEY_MAX_LENGTH = 64; // question_outcomes·token_reservations.request_key

    private final WidgetTokenVerifier widgetTokenVerifier;
    private final WidgetRateLimiter widgetRateLimiter;
    private final ChatbotService chatbotService;
    private final TokenReservationService tokenReservationService;
    private final QuestionOutcomeService questionOutcomeService;
    private final RagAnswerService ragAnswerService;
    private final QuestionRewriter questionRewriter;
    private final TransactionTemplate transaction;
    private final TokenWalletQueryService tokenWalletQueryService;
    private final AiConcurrencyLimiter aiConcurrencyLimiter;

    // TX1 결과. reservationId가 null이면 토큰 부족으로 이미 끝남
    private record Prepared(QuestionSnapshot snapshot, Long reservationId) {}

    public QuestionResponse ask(String publicId, String authorizationHeader, String clientIp, QuestionRequest request) {
        WidgetSession session = widgetTokenVerifier.verify(publicId, authorizationHeader);
        String requestKey = requireRequestKey(request.requestKey());
        String question = requireQuestion(request.question());
        List<Turn> context = requireContext(request.context());
        // 잠금 없이 먼저 봄 → 꺼진 챗봇 요청은 빈도 한도를 쓰지 않음. 진짜 확인은 TX1 잠금 아래에서
        WidgetBotView bot = chatbotService.findWidgetBot(publicId);
        if (!bot.serviceAvailable()) {
            throw new BusinessException(WidgetErrorCode.BOT_UNAVAILABLE);
        }
        widgetRateLimiter.checkQuestion(session.tokenId(), clientIp);

        long botId = session.botId();
        // 부족 우선 검사: 쓸 토큰이 없으면 슬롯 없이 TX1로 → INSUFFICIENT_TOKEN 1건 기록 (부족한 방문자가 자리를 차지하지 않음)
        // 잠그지 않은 값이라 그사이 충전되면 슬롯 없이 AI를 1건 부를 수 있음 → 드물어서 허용 (#68 합의)
        boolean slotNeeded = tokenWalletQueryService.hasUsable(botId);
        if (slotNeeded && !aiConcurrencyLimiter.tryAcquire()) {
            throw new BusinessException(WidgetErrorCode.AI_CONCURRENCY_LIMIT);
        }
        try {
            Prepared prepared = transaction.execute(status -> reserve(botId, requestKey));
            QuestionSnapshot snapshot = prepared.snapshot();
            if (prepared.reservationId() == null) {
                return QuestionResponse.notAnswered(Outcome.INSUFFICIENT_TOKEN, snapshot);
            }

            RagAnswer rag = answer(botId, snapshot, context, question);
            Outcome outcome = transaction.execute(status -> settle(botId, requestKey, prepared, rag));
            return outcome == Outcome.ANSWERED
                ? QuestionResponse.answered(rag.answer())
                : QuestionResponse.notAnswered(outcome, snapshot);
        } finally {
            if (slotNeeded) {
                aiConcurrencyLimiter.release(); // 정산(TX2)까지 끝난 뒤, 중간 예외(재요청 409 등)에도 반드시 반납
            }
        }
    }

    private Prepared reserve(long botId, String requestKey) {
        chatbotService.lockBot(botId);
        QuestionSnapshot snapshot = chatbotService.snapshotForQuestion(botId); // 운영 불가면 BOT_UNAVAILABLE
        if (questionOutcomeService.exists(botId, requestKey)) {
            throw new BusinessException(ChatbotErrorCode.QUESTION_ALREADY_PROCESSED);
        }
        ReserveResult result = tokenReservationService.reserve(
            botId, requestKey, snapshot.knowledgeVersionId(), snapshot.settingId());
        return switch (result) {
            case ReserveResult.Reserved reserved -> new Prepared(snapshot, reserved.reservationId());
            case ReserveResult.Insufficient insufficient -> {
                // 부족도 질문 수에 포함 (BR-STAT-01) → 같은 트랜잭션에서 기록
                questionOutcomeService.recordOnce(botId, requestKey, Outcome.INSUFFICIENT_TOKEN,
                    snapshot.knowledgeVersionId(), snapshot.settingId());
                yield new Prepared(snapshot, null);
            }
            case ReserveResult.Duplicate duplicate -> throw new BusinessException(duplicate.inProgress()
                ? ChatbotErrorCode.QUESTION_IN_PROGRESS
                : ChatbotErrorCode.QUESTION_ALREADY_PROCESSED);
        };
    }

    // RagAnswerService는 검색·LLM 오류를 ERROR로 돌려줌. 그 밖의 예외(버그)도 예약을 바로 돌려주도록 ERROR로 바꿈
    // 재구성이 실패하면 예외 → 아래 catch에서 ERROR. 원래 질문으로 검색하지 않음 (RAG-D03)
    private RagAnswer answer(long botId, QuestionSnapshot snapshot, List<Turn> context, String question) {
        try {
            String searchQuestion = context.isEmpty() ? question : questionRewriter.rewrite(context, question);
            return ragAnswerService.answer(snapshot.knowledgeVersionId(), snapshot.settingId(), searchQuestion);
        } catch (RuntimeException e) {
            // 예외 메시지에 질문이 섞일 수 있어 종류만 남김 (SEC-11)
            log.error("방문자 질문 답변 실패 (bot {}): {}", botId, e.getClass().getName());
            return new RagAnswer(RagAnswerService.Outcome.ERROR, null, List.of(), RagAnswerService.LLM_ERROR);
        }
    }

    private Outcome settle(long botId, String requestKey, Prepared prepared, RagAnswer rag) {
        chatbotService.lockBot(botId); // 정산 트랜잭션 첫 줄 (잠금 순서 bot → wallet → lot → reservation)
        Outcome outcome = switch (rag.outcome()) {
            case ANSWERED -> Outcome.ANSWERED;
            case FALLBACK -> Outcome.FALLBACK;
            case ERROR -> Outcome.ERROR;
        };
        Settlement settlement = outcome == Outcome.ANSWERED ? Settlement.CONFIRM : Settlement.RETURN;
        if (!tokenReservationService.settle(prepared.reservationId(), settlement)) {
            outcome = Outcome.ERROR; // 90초가 지나 이미 회수됨 → 늦게 온 답변은 버림 (차감 없음)
        }
        QuestionSnapshot snapshot = prepared.snapshot();
        questionOutcomeService.recordOnce(botId, requestKey, outcome, snapshot.knowledgeVersionId(), snapshot.settingId());
        return outcome;
    }

    private static String requireRequestKey(String requestKey) {
        if (requestKey == null || requestKey.isBlank() || requestKey.length() > REQUEST_KEY_MAX_LENGTH) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
        return requestKey;
    }

    // 방문자 브라우저가 보낸 값이라 믿지 않음. 잘라내지 않고 거절
    private static List<Turn> requireContext(List<Turn> context) {
        if (context == null) {
            return List.of();
        }
        if (context.size() > CONTEXT_MAX_TURNS) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
        for (Turn turn : context) {
            if (turn == null || turn.answer() == null || turn.answer().isBlank()
                    || turn.answer().length() > CONTEXT_ANSWER_MAX_LENGTH) {
                throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
            }
            requireQuestion(turn.question());
        }
        return context;
    }

    // 앞뒤 공백을 뺀 뒤 1~500자 (내부 공백·줄바꿈 포함). 잘라내지 않고 거절
    private static String requireQuestion(String question) {
        String stripped = question == null ? "" : question.strip();
        if (stripped.isEmpty() || stripped.length() > QUESTION_MAX_LENGTH) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
        return stripped;
    }
}
