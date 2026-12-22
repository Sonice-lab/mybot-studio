package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.payment.refund.entity.RefundExecutionStatus;
import com.ragdesk.platform.payment.refund.service.RefundExecutionTx.ItemPlan;
import com.ragdesk.platform.payment.refund.service.RefundExecutionTx.ReconcileTarget;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// 환불 대조 (#69, API-07-07, 상세설계 "환불 대조"): PG를 다시 부르지 않고 조회만 해서 불명 항목을 확정
// 대상 조회 → PG 취소 누적액 조회(트랜잭션 밖) → 판단 → 반영(잠근 뒤 재확인) → 요청 결과(TX C)
// 판단: PG 누적액 = 우리 환불액 + 항목 금액 → 성공
//       PG 누적액 = 우리 환불액이고 마지막 시도 후 FAIL_GRACE 지남 → 실패 (운영자 재시도 가능)
//       그 외(조회 실패·진행 중 취소·금액 불일치) → 보류
@Service
public class RefundReconcileFacade {

    // 결과 기록 없이 이만큼 멈춘 진행 중 항목도 대조 (PG 호출 중 서버 중단)
    static final Duration STALE_PROCESSING = Duration.ofMinutes(10);
    // PG가 늦게 처리할 수 있어, 마지막 시도 후 이만큼은 "취소 기록 없음"을 실패로 단정하지 않음
    static final Duration FAIL_GRACE = Duration.ofMinutes(10);

    public enum Result { RESOLVED, UNCONFIRMED, NOT_TARGET }

    private static final Logger log = LoggerFactory.getLogger(RefundReconcileFacade.class);

    private final RefundExecutionTx executionTx;
    private final ObjectProvider<PaymentGateway> gatewayProvider;
    private final Clock clock;

    public RefundReconcileFacade(RefundExecutionTx executionTx, ObjectProvider<PaymentGateway> gatewayProvider,
                                 Clock clock) {
        this.executionTx = executionTx;
        this.gatewayProvider = gatewayProvider;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.NEVER)
    public Result reconcile(long itemId) {
        PaymentGateway gateway = gatewayProvider.getIfAvailable();
        if (gateway == null) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE); // PG가 없는 환경에서는 대조 불가
        }
        Instant now = clock.instant();
        Optional<ReconcileTarget> found = executionTx.findReconcileTarget(itemId, now.minus(STALE_PROCESSING));
        if (found.isEmpty()) {
            return Result.NOT_TARGET;
        }
        ReconcileTarget target = found.get();
        ItemPlan item = target.plan().items().getFirst();

        OptionalLong cancelled = gateway.getCancelledAmount(item.pgPaymentId());
        if (cancelled.isEmpty()) {
            return Result.UNCONFIRMED;
        }
        RefundExecutionStatus result = decide(cancelled.getAsLong(), target, item, now);
        if (result == null) {
            return Result.UNCONFIRMED;
        }
        try {
            executionTx.resolveItem(target, result);
        } catch (RefundExecutionTx.ReconcileSkipped e) {
            return Result.NOT_TARGET;
        }
        executionTx.complete(target.plan());
        return Result.RESOLVED;
    }

    // 확정할 수 없으면 null
    private static RefundExecutionStatus decide(long cancelled, ReconcileTarget target, ItemPlan item, Instant now) {
        long refunded = target.refundedAmount();
        if (cancelled == refunded + item.amount()) {
            return RefundExecutionStatus.SUCCEEDED;
        }
        if (cancelled == refunded) {
            return target.attemptStartedAt().isBefore(now.minus(FAIL_GRACE)) ? RefundExecutionStatus.FAILED : null;
        }
        log.warn("환불 대조 금액 불일치, 운영자 확인 필요: refund item {}, PG 누적 {}, 기록 {}, 항목 {}",
            item.itemId(), cancelled, refunded, item.amount());
        return null;
    }
}
