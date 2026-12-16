package com.ragdesk.platform.payment.service;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.global.external.payment.PgPayment;
import com.ragdesk.platform.global.external.payment.PgStatus;
import com.ragdesk.platform.payment.dto.OrderView;
import com.ragdesk.platform.payment.error.PaymentErrorCode;
import com.ragdesk.platform.payment.service.PaymentApprovalStartTx.ApprovalPlan;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PaymentReconcileFacade {

    private final PaymentApprovalStartTx approvalStartTx;
    private final ObjectProvider<PaymentGateway> paymentGatewayProvider;
    private final PaymentConfirmationTx paymentConfirmationTx;
    private final PaymentOrderViewService orderViewService;

    @Transactional(propagation = Propagation.NEVER)
    public ConfirmResult confirm(LoginUser actor, Long orderId, String paymentToken) {
        PaymentGateway paymentGateway = paymentGatewayProvider.getIfAvailable();
        if (paymentGateway == null) {
            throw new BusinessException(PaymentErrorCode.PAYMENT_GATEWAY_UNAVAILABLE);
        }

        ApprovalPlan plan = approvalStartTx.prepare(actor, orderId, paymentToken);
        if (plan.alreadyPaid()) {
            return new ConfirmResult(orderViewService.getOrder(actor, orderId), false);
        }

        PgPayment approval = plan.startApproval()
            ? paymentGateway.confirm(plan.pgPaymentId(), plan.amount(), paymentToken)
            : null;
        PgPayment lookup = paymentGateway.getPayment(plan.pgPaymentId());

        if (lookup.status() == PgStatus.PENDING) {
            OrderView order = orderViewService.getOrder(actor, orderId);
            return new ConfirmResult(order, !"PAID".equals(order.status()));
        }

        if (lookup.status() == PgStatus.FAILED) {
            if (!paymentConfirmationTx.recordFailure(orderId, lookup)) {
                throw new BusinessException(PaymentErrorCode.PAYMENT_CONFIRMATION_REJECTED);
            }

            OrderView order = orderViewService.getOrder(actor, orderId);
            if ("PAID".equals(order.status())) {
                return new ConfirmResult(order, false);
            }
            throw new BusinessException(PaymentErrorCode.PAYMENT_APPROVAL_FAILED);
        }

        PgPayment successfulApproval = approval != null && approval.status() == PgStatus.SUCCEEDED
            ? approval
            : null;
        paymentConfirmationTx.confirm(orderId, lookup, successfulApproval)
            .orElseThrow(() -> new BusinessException(PaymentErrorCode.PAYMENT_CONFIRMATION_REJECTED));

        return new ConfirmResult(orderViewService.getOrder(actor, orderId), false);
    }

    public record ConfirmResult(OrderView order, boolean pending) {
    }
}
