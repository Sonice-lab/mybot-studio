package com.ragdesk.platform.payment.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.application.service.ProductionPaymentWorkSignalService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.error.PaymentErrorCode;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PaymentApprovalStartTx {

    private final PaymentOrderRepository orderRepository;
    private final AccountService accountService;
    private final ChatbotService chatbotService;
    private final Clock clock;
    private final ProductionPaymentWorkSignalService productionPaymentWorkSignalService;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ApprovalPlan prepare(LoginUser actor, Long orderId, String paymentToken) {
        if (actor == null) {
            throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
        }
        if (actor.role() != Role.CLIENT) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }

        Long workspaceId = accountService.requireWorkspace(actor);
        PaymentOrder order = orderRepository.findByIdForUpdate(orderId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        chatbotService.requireOwnedBot(order.getBotId(), workspaceId);

        if ("PAID".equals(order.getStatus())) {
            return new ApprovalPlan(order.getPgPaymentId(), order.getAmount(), false, true);
        }

        if (PaymentOrderActionPolicy.canCheckResult(order.getStatus())) {
            return new ApprovalPlan(
                order.getPgPaymentId(), order.getAmount(), false, false
            );
        }

        Instant now = clock.instant();
        if ("EXPIRED".equals(order.getStatus())
            || ("CREATED".equals(order.getStatus())
            && PaymentOrderActionPolicy.isExpired(order.getExpiresAt(), now))) {
            throw new BusinessException(PaymentErrorCode.ORDER_EXPIRED);
        }

        if (!PaymentOrderActionPolicy.canContinue(
            order.getStatus(),
            order.getPendingSlot(),
            order.getApprovalCommittedAt(),
            order.getExpiresAt(),
            now
        )) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        if (paymentToken == null || paymentToken.isBlank()) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        order.startApproval(now.truncatedTo(ChronoUnit.MICROS));

        if ("PRODUCTION".equals(order.getKind())) {
            productionPaymentWorkSignalService.appendPaymentChangedSignal(
                order.getQuoteId(),
                order.getBotId()
            );
        }

        return new ApprovalPlan(order.getPgPaymentId(), order.getAmount(), true, false);
    }

    public record ApprovalPlan(
        String pgPaymentId,
        long amount,
        boolean startApproval,
        boolean alreadyPaid
    ) {
    }
}
