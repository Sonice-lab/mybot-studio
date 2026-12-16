package com.ragdesk.platform.payment.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.payment.dto.OrderView;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import com.ragdesk.platform.payment.repository.PaymentRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentOrderViewService {

    private final PaymentOrderRepository orderRepository;
    private final PaymentRepository paymentRepository;
    private final AccountService accountService;
    private final ChatbotService chatbotService;
    private final OrderView.PgCheckout pgCheckout;

    public PaymentOrderViewService(
        PaymentOrderRepository orderRepository,
        PaymentRepository paymentRepository,
        AccountService accountService,
        ChatbotService chatbotService,
        @Value("${PORTONE_STORE_ID:}") String storeId,
        @Value("${PORTONE_CHANNEL_KEY:}") String channelKey
    ) {
        this.orderRepository = orderRepository;
        this.paymentRepository = paymentRepository;
        this.accountService = accountService;
        this.chatbotService = chatbotService;
        this.pgCheckout = storeId.isBlank() || channelKey.isBlank()
            ? null
            : new OrderView.PgCheckout(storeId, channelKey);
    }

    @Transactional(readOnly = true)
    public OrderView getOrder(LoginUser actor, Long orderId) {
        if (actor == null) {
            throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
        }

        PaymentOrder order = orderRepository.findById(orderId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        if (actor.role() == Role.CLIENT) {
            Long workspaceId = accountService.requireWorkspace(actor);
            chatbotService.requireOwnedBot(order.getBotId(), workspaceId);
        } else if (actor.role() != Role.ADMIN) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }

        String paymentId = paymentRepository.findByOrderId(orderId)
            .map(payment -> payment.getId().toString())
            .orElse(null);
        return toView(order, paymentId);
    }

    public OrderView createdOrder(PaymentOrder order) {
        return toView(order, null);
    }

    private OrderView toView(PaymentOrder order, String paymentId) {
        Long quoteId = order.getQuoteId();
        return new OrderView(
            order.getId().toString(),
            order.getBotId().toString(),
            quoteId == null ? null : quoteId.toString(),
            order.getKind(),
            order.getAmount(),
            order.getCurrency(),
            order.getPgPaymentId(),
            order.getStatus(),
            order.getExpiresAt(),
            order.getTokenQuantity(),
            paymentId,
            pgCheckout
        );
    }
}
