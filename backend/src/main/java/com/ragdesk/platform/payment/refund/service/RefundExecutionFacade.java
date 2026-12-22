package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.global.external.payment.PgRefund;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.payment.refund.entity.RefundExecutionStatus;
import com.ragdesk.platform.payment.refund.service.RefundExecutionTx.ExecutionPlan;
import com.ragdesk.platform.payment.refund.service.RefundExecutionTx.ItemPlan;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;


import java.util.Optional;

// 승인된 환불 1건의 PG 실행 (#31 4차): TX A(시작 기록) → PG 환불(트랜잭션 밖) → TX B(결과 반영)
// PG 결과가 애매하면 실패로 단정하지 않고 UNKNOWN (돈이 나갔을 수 있음, 대조는 P1 #69)
@Service
public class RefundExecutionFacade {

    private static final Logger log = LoggerFactory.getLogger(RefundExecutionFacade.class);

    private final RefundExecutionTx executionTx;
    private final ObjectProvider<PaymentGateway> gatewayProvider;

    public RefundExecutionFacade(RefundExecutionTx executionTx, ObjectProvider<PaymentGateway> gatewayProvider) {
        this.executionTx = executionTx;
        this.gatewayProvider = gatewayProvider;
    }

    @Transactional(propagation = Propagation.NEVER)
    public void execute(long refundId) {
        PaymentGateway gateway = gatewayProvider.getIfAvailable();
        if (gateway == null) {
            // 실제 PG가 아직 없는 환경: 승인 상태로 두고 다음에 다시 시도
            log.warn("PG가 없어 환불 실행을 보류함: refund {}", refundId);
            return;
        }

        Optional<ExecutionPlan> started;
        try {
            started = executionTx.start(refundId);
        } catch (RefundExecutionTx.ExecutionSkipped e) {
            return; // 작업 상태 변경까지 되돌림 → 다음 주기에 다시
        }
        if (started.isEmpty()) {
            return;
        }
        ExecutionPlan plan = started.get();
        // 고객이 쓴 사유는 PG로 보내지 않음 (개인정보 최소화)
        String pgReason = pgReason(plan);

        // 항목마다 PG 호출 → 바로 결과 기록 (중간에 멈춰도 끝난 항목의 결과는 남음)
        for (ItemPlan item : plan.items()) {
            Outcome outcome = callGateway(gateway, item, pgReason);
            executionTx.finishItem(plan, item, outcome.status(), outcome.errorCode());
        }
        executionTx.complete(plan);
    }

    // 확정 실패 항목 재시도 (#69, API-07-08). 운영자 요청 안에서 바로 실행하고 PG 결과까지 반영
    @Transactional(propagation = Propagation.NEVER)
    public void retry(long itemId) {
        PaymentGateway gateway = gatewayProvider.getIfAvailable();
        if (gateway == null) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE); // PG가 없는 환경에서는 재시도 불가
        }
        ExecutionPlan plan = executionTx.startRetry(itemId);
        ItemPlan item = plan.items().getFirst();
        Outcome outcome = callGateway(gateway, item, pgReason(plan));
        executionTx.finishItem(plan, item, outcome.status(), outcome.errorCode());
        executionTx.complete(plan);
    }

    // 고객이 쓴 사유는 PG로 보내지 않음 (개인정보 최소화)
    private static String pgReason(ExecutionPlan plan) {
        return switch (plan.kind()) {
            case GENERAL_TOKEN -> "토큰 환불 #";
            case LATE_PAYMENT -> "지연 결제 환불 #";
            default -> "최초 제작비 환불 #";
        } + plan.refundId();
    }

    // PG 결과가 애매하면 실패로 단정하지 않고 UNKNOWN (돈이 나갔을 수 있음)
    private Outcome callGateway(PaymentGateway gateway, ItemPlan item, String pgReason) {
        try {
            PgRefund refund = gateway.refund(item.pgPaymentId(), item.amount(), pgReason);
            return switch (refund.status()) {
                case SUCCEEDED -> refund.amount() == item.amount()
                    ? new Outcome(RefundExecutionStatus.SUCCEEDED, null)
                    : new Outcome(RefundExecutionStatus.UNKNOWN, null); // 금액이 다르면 성공으로 단정하지 않음
                case FAILED -> new Outcome(RefundExecutionStatus.FAILED, "PG_FAILED");
                case PENDING -> new Outcome(RefundExecutionStatus.UNKNOWN, null);
            };
        } catch (RuntimeException e) {
            log.warn("PG 환불 호출 결과를 알 수 없음: refund item {}", item.itemId(), e);
            return new Outcome(RefundExecutionStatus.UNKNOWN, "PG_ERROR");
        }
    }

    private record Outcome(RefundExecutionStatus status, String errorCode) {
    }
}
