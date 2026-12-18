package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import com.ragdesk.platform.payment.refund.entity.*;
import com.ragdesk.platform.payment.refund.repository.RefundAttemptRepository;
import com.ragdesk.platform.payment.refund.repository.RefundItemRepository;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import com.ragdesk.platform.payment.service.PaymentRefundSupport;
import com.ragdesk.platform.payment.service.PaymentRefundSupport.RefundablePayment;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.ragdesk.platform.token.service.TokenLotRefundService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;



// 환불 PG 실행의 두 트랜잭션 (#31 4차). PG 호출은 이 둘 사이, 트랜잭션 밖에서 (RefundExecutionFacade)
// 잠금 순서(두 트랜잭션 같음): bot → refund_request → payment(계약 A·C)
// 범위: 고객 신청 최초 제작비(제작 완료 후) + 기본 토큰 회수, 일반 토큰 환불(#69, 묶음 회수). 비례 환불·재시도·대조는 #69 이후
// 제작 작업은 바꾸지 않음: 완료(COMPLETED)된 작업은 제작 이력으로 유지하고 챗봇만 종료(REVOKED)
//   계약 B(startRefund·completeRefund)는 결제 후 미완료 작업용(COMPLETED 불가) → 완료 전 제작 불가 환불(P1 #80)에서 사용
@Component
public class RefundExecutionTx {

    private final ChatbotService chatbotService;
    private final PaymentRefundSupport paymentRefundSupport;
    private final NotificationService notificationService;
    private final RefundRequestRepository requestRepository;
    private final RefundItemRepository itemRepository;
    private final RefundAttemptRepository attemptRepository;
    private final RefundLockSupport lockSupport;
    private final Clock clock;
    private final TokenLotRefundService tokenLotRefundService;
    private final GeneralTokenLotSupport generalTokenLots;


    RefundExecutionTx(ChatbotService chatbotService, PaymentRefundSupport paymentRefundSupport,
                             NotificationService notificationService, RefundRequestRepository requestRepository,
                             RefundItemRepository itemRepository, RefundAttemptRepository attemptRepository,
                             RefundLockSupport lockSupport, Clock clock, TokenLotRefundService tokenLotRefundService, GeneralTokenLotSupport generalTokenLots) {
        this.chatbotService = chatbotService;
        this.paymentRefundSupport = paymentRefundSupport;
        this.notificationService = notificationService;
        this.requestRepository = requestRepository;
        this.itemRepository = itemRepository;
        this.attemptRepository = attemptRepository;
        this.lockSupport = lockSupport;
        this.clock = clock;
        this.tokenLotRefundService = tokenLotRefundService;
        this.generalTokenLots = generalTokenLots;
    }

    // TX A: 실행 시작. 다른 실행이 먼저 시작했거나 실행할 상태가 아니면 비어 있음 (아무것도 바꾸지 않음)
    @Transactional
    public Optional<ExecutionPlan> start(long refundId) {
        // ① 바뀌지 않는 값(bot·결제 ID)만 잠금 없이 읽음 — 잠금 순서를 지키려고
        RefundRequest snapshot = requestRepository.findById(refundId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        if (!snapshot.isExecutable()) {
            return Optional.empty();
        }
        List<RefundItem> items = itemRepository.findByRefundIdOrderByIdAsc(refundId);
        if (items.size() != 1) {
            throw new IllegalStateException("1차는 결제 1건 환불만 실행: " + refundId);
        }
        long botId = snapshot.getBotId();
        RefundItem item = items.getFirst();
        long paymentId = item.getPaymentId();

        // ② 챗봇 잠금 (잠금 순서의 첫 단계)
        chatbotService.lockBot(botId);

        // ③ 요청 행 잠금 후 재확인: 동시에 다른 실행이 먼저 시작했으면 여기서 빠짐 → PG 두 번 호출 방지
        RefundRequest request = lockSupport.lock(refundId);
        if (!request.isExecutable()) {
            return Optional.empty();
        }

        // ④ 계약 A: 결제 행 잠금 후 재확인 — 미환불액이 항목 금액과 같은지 + 종류별 조건
        RefundablePayment payment = paymentRefundSupport.findRefundablePayment(paymentId)
            .orElseThrow(() -> new IllegalStateException("환불할 결제가 없음: " + paymentId));
        if (payment.refundableAmount() != item.getAmount()) {
            throw new IllegalStateException("실행 조건과 다른 결제 금액: refund " + refundId);
        }
        if (request.getKind() == RefundKind.GENERAL_TOKEN) {
            generalTokenLots.requireStillUnused(request); // 일반 토큰: 묶음이 그대로 잠겨 있고 미사용 (payment 다음 wallet → lot)
        } else if (!"COMPLETED".equals(payment.jobStatus())) {
            throw new IllegalStateException("1차 실행 조건과 다른 결제: refund " + refundId);
        }

        // ⑤ 시작 기록 후 커밋 → 그 뒤에 PG 호출 (pg_started_at = 실행 시작 시점, 상세설계 11장)
        Instant now = clock.instant();
        request.startExecution(now);
        item.startProcessing(now);
        RefundAttempt attempt = attemptRepository.save(RefundAttempt.start(item.getId(), 1, now));
        return Optional.of(new ExecutionPlan(refundId, botId, paymentId, item.getId(), attempt.getId(),
            payment.pgPaymentId(), item.getAmount(), request.getRequesterId(), request.getKind()));
    }

    // TX B: PG 결과 반영
    @Transactional
    public void finish(ExecutionPlan plan, RefundExecutionStatus result, String errorCode) {
        chatbotService.lockBot(plan.botId());
        RefundRequest request = lockSupport.lock(plan.refundId());
        RefundItem item = itemRepository.findById(plan.itemId()).orElseThrow();
        RefundAttempt attempt = attemptRepository.findById(plan.attemptId()).orElseThrow();

        Instant now = clock.instant();
        attempt.finish(result, errorCode, now);
        item.finish(result, now);
        switch (result) {
            case SUCCEEDED -> {
                paymentRefundSupport.applyRefund(plan.paymentId(), plan.amount()); // 계약 C (결제 행)
                request.finishExecution(RefundStatus.COMPLETED, now);
                if (plan.kind() == RefundKind.GENERAL_TOKEN) {
                    generalTokenLots.recover(request); // 그 묶음만 회수, 챗봇은 계속 운영
                    notifyCustomer(plan, "REFUND_COMPLETED", "토큰 환불이 완료되었습니다.");
                } else {
                    chatbotService.revoke(plan.botId()); // 최초 환불 완료 → 챗봇 종료
                    tokenLotRefundService.recoverBasic(plan.botId()); // 남은 기본 토큰 회수 (AC-47c, 원장 RECOVER)
                    notifyCustomer(plan, "REFUND_COMPLETED", "환불이 완료되었습니다. 챗봇 서비스는 종료되었습니다.");
                }
            }
            case FAILED -> {
                request.finishExecution(RefundStatus.FAILED, now);
                if (plan.kind() == RefundKind.GENERAL_TOKEN) {
                    // 확정 실패: 기존 요청은 종료하고 잠금 해제, 재시도 없이 새 신청 (BR-REF-04)
                    generalTokenLots.unlock(request);
                    notifyCustomer(plan, "REFUND_FAILED",
                        "토큰 환불 처리에 실패했습니다. 토큰은 다시 사용할 수 있으며, 필요하면 새로 신청해 주세요.");
                } else {
                    // 최초 환불: 차단 유지, 재시도는 P1 #69
                    notifyCustomer(plan, "REFUND_FAILED", "환불 처리에 실패했습니다. 운영자가 확인한 뒤 안내드립니다.");
                }
            }
            default -> request.finishExecution(RefundStatus.UNKNOWN, now); // 돈이 나갔는지 모름 → 차단·묶음 잠금 유지, 대조(P1 #69)
        }
    }

    private void notifyCustomer(ExecutionPlan plan, String event, String message) {
        if (plan.requesterId() == null) {
            return; // 시스템 자동 등록(P1)은 알릴 신청자가 없음
        }
        notificationService.recordOnce(plan.requesterId(), event + ":refund:" + plan.refundId(),
            NotificationType.REFUND_RESULT,
            new NotificationTarget(NotificationTargetType.REFUND_REQUEST, plan.refundId()), message);
    }

    // TX A가 정한 실행 대상. PG 호출과 TX B에 그대로 넘김
    public record ExecutionPlan(long refundId, long botId, long paymentId, long itemId, long attemptId,
                                String pgPaymentId, long amount, Long requesterId, RefundKind kind) {
    }
}
