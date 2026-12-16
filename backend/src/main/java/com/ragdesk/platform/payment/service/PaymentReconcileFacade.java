package com.ragdesk.platform.payment.service;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.global.external.payment.PgPayment;
import com.ragdesk.platform.payment.service.PaymentApprovalStartTx.ApprovalPlan;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PaymentReconcileFacade {

    private final PaymentApprovalStartTx approvalStartTx;
    private final PaymentGateway paymentGateway;

    @Transactional(propagation = Propagation.NEVER)
    public PgPayment confirm(LoginUser actor, Long orderId, String paymentToken) {
        ApprovalPlan plan = approvalStartTx.prepare(actor, orderId, paymentToken);

        if (plan.startApproval()) {
            paymentGateway.confirm(plan.pgPaymentId(), plan.amount(), paymentToken);
        }

        return paymentGateway.getPayment(plan.pgPaymentId());
    }
}
