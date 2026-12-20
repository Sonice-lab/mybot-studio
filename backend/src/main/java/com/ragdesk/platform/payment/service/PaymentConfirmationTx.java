package com.ragdesk.platform.payment.service;

import com.ragdesk.platform.application.service.ProductionPaymentCompletionService;
import com.ragdesk.platform.application.service.ProductionPaymentCompletionService.ProductionTarget;
import com.ragdesk.platform.application.service.ProductionPaymentWorkSignalService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.external.payment.PgPayment;
import com.ragdesk.platform.global.external.payment.PgStatus;
import com.ragdesk.platform.payment.entity.Payment;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import com.ragdesk.platform.payment.repository.PaymentRepository;
import com.ragdesk.platform.token.service.TokenGrantService;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PaymentConfirmationTx {

    private final PaymentOrderRepository orders;
    private final PaymentRepository payments;
    private final ChatbotService chatbotService;
    private final ProductionPaymentCompletionService productionCompletion;
    private final TokenGrantService tokenGrantService;
    private final Clock clock;
    private final ProductionPaymentWorkSignalService productionPaymentWorkSignalService;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<Long> confirm(Long orderId, PgPayment lookup, PgPayment approvalResponse) {
        if (lookup.status() != PgStatus.SUCCEEDED) {
            return Optional.empty();
        }

        // 잠금 전에는 엔티티 대신 변경되지 않는 잠금 대상 ID만 읽는다.
        PaymentOrderRepository.ConfirmationTarget target = orders.findConfirmationTarget(orderId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        chatbotService.lockBot(target.getBotId());

        ProductionTarget production = target.getQuoteId() == null
            ? null
            : productionCompletion.lockTarget(target.getQuoteId(), target.getBotId());

        PaymentOrder order = orders.findByIdForUpdate(orderId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        if (!matchesOrder(order, lookup, approvalResponse)) {
            return Optional.empty();
        }

        Optional<Payment> existing = payments.findByOrderId(orderId);
        if (existing.isPresent()) {
            Payment payment = existing.get();
            return lookup.pgTransactionId().equals(payment.getPgTransactionId())
                ? Optional.of(payment.getId())
                : Optional.empty();
        }

        if ((! "PENDING".equals(order.getStatus()) && !"UNKNOWN".equals(order.getStatus()))
            || !Integer.valueOf(1).equals(order.getPendingSlot())
            || !hasValidApprovalStart(order)) {
            return Optional.empty();
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Payment payment = payments.saveAndFlush(Payment.confirmed(
            order.getId(), lookup.pgTransactionId(), order.getAmount(), lookup.paidAt(), now
        ));
        applyBenefits(order, production, payment.getId());
        order.completePayment(now);
        return Optional.of(payment.getId());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean recordFailure(Long orderId, PgPayment lookup) {
        if (lookup.status() != PgStatus.FAILED) {
            return false;
        }

        PaymentOrder order = orders.findByIdForUpdate(orderId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        if (!order.getPgPaymentId().equals(lookup.paymentId())) {
            return false;
        }

        if ("PAID".equals(order.getStatus()) || "FAILED".equals(order.getStatus())) {
            return true;
        }

        if ((!"PENDING".equals(order.getStatus()) && !"UNKNOWN".equals(order.getStatus()))
            || !Integer.valueOf(1).equals(order.getPendingSlot())
            || !hasValidApprovalStart(order)) {
            return false;
        }

        order.failPayment(clock.instant().truncatedTo(ChronoUnit.MICROS));

        if ("PRODUCTION".equals(order.getKind())) {
            productionPaymentWorkSignalService.appendPaymentChangedSignal(
                order.getQuoteId(),
                order.getBotId()
            );
        }

        return true;
    }

    private boolean matchesOrder(PaymentOrder order, PgPayment lookup, PgPayment approvalResponse) {
        if (!order.getPgPaymentId().equals(lookup.paymentId())
            || order.getAmount() != lookup.amount()
            || !"KRW".equals(order.getCurrency())
            || !order.getCurrency().equals(lookup.currency())
            || lookup.pgTransactionId() == null
            || lookup.pgTransactionId().isBlank()
            || lookup.paidAt() == null) {
            return false;
        }

        return approvalResponse == null
            || (approvalResponse.status() == PgStatus.SUCCEEDED
            && lookup.paymentId().equals(approvalResponse.paymentId())
            && lookup.pgTransactionId().equals(approvalResponse.pgTransactionId()));
    }

    private boolean hasValidApprovalStart(PaymentOrder order) {
        Instant startedAt = order.getApprovalCommittedAt();
        return startedAt != null && !startedAt.isAfter(order.getExpiresAt());
    }

    private void applyBenefits(PaymentOrder order, ProductionTarget production, Long paymentId) {
        if ("PRODUCTION".equals(order.getKind()) && production != null) {
            productionCompletion.complete(production, paymentId);
            return;
        }

        Integer quantity = order.getTokenQuantity();
        if ("TOKEN".equals(order.getKind()) && production == null && quantity != null && quantity > 0) {
            tokenGrantService.grantPurchased(order.getBotId(), paymentId, quantity);
            return;
        }

        throw new BusinessException(CommonErrorCode.INVALID_STATE);
    }
}
