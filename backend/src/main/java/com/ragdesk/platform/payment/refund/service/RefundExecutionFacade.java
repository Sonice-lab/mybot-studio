package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.global.external.payment.PgRefund;
import com.ragdesk.platform.payment.refund.entity.RefundExecutionStatus;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.service.RefundExecutionTx.ExecutionPlan;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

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
            // 실제 PG가 아직 없는 환경(prod, #13 전): 승인 상태로 두고 다음에 다시 시도
            log.warn("PG가 없어 환불 실행을 보류함: refund {}", refundId);
            return;
        }

        Optional<ExecutionPlan> started = executionTx.start(refundId);
        if (started.isEmpty()) {
            return;
        }
        ExecutionPlan plan = started.get();

        RefundExecutionStatus result;
        String errorCode = null;
        try {
            // 고객이 쓴 사유는 PG로 보내지 않음 (개인정보 최소화)
            String pgReason = plan.kind() == RefundKind.GENERAL_TOKEN ? "토큰 환불 #" : "최초 제작비 환불 #";
            PgRefund refund = gateway.refund(plan.pgPaymentId(), plan.amount(), pgReason + refundId);
            result = switch (refund.status()) {
                case SUCCEEDED -> refund.amount() == plan.amount()
                    ? RefundExecutionStatus.SUCCEEDED
                    : RefundExecutionStatus.UNKNOWN; // 금액이 다르면 성공으로 단정하지 않음
                case FAILED -> RefundExecutionStatus.FAILED;
                case PENDING -> RefundExecutionStatus.UNKNOWN;
            };
            if (result == RefundExecutionStatus.FAILED) {
                errorCode = "PG_FAILED";
            }
        } catch (RuntimeException e) {
            log.warn("PG 환불 호출 결과를 알 수 없음: refund {}", refundId, e);
            result = RefundExecutionStatus.UNKNOWN;
            errorCode = "PG_ERROR";
        }

        executionTx.finish(plan, result, errorCode);
    }
}
