package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.payment.dto.OrderView;
import com.ragdesk.platform.payment.entity.Payment;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import com.ragdesk.platform.payment.repository.PaymentRepository;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PaymentOrderViewServiceTest {

    private final PaymentOrderRepository orders = mock(PaymentOrderRepository.class);
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final AccountService accounts = mock(AccountService.class);
    private final ChatbotService chatbots = mock(ChatbotService.class);
    private final PaymentOrderViewService service = new PaymentOrderViewService(
        orders, payments, accounts, chatbots, "test-store", "test-channel"
    );

    @Test
    void 소유_고객에게_주문과_공개_결제창_설정을_반환한다() {
        LoginUser actor = actor(Role.CLIENT);
        mockOrder();
        when(accounts.requireWorkspace(actor)).thenReturn(30L);
        when(payments.findByOrderId(1L)).thenReturn(Optional.empty());

        OrderView view = service.getOrder(actor, 1L);

        verify(chatbots).requireOwnedBot(10L, 30L);
        assertThat(view.id()).isEqualTo("1");
        assertThat(view.botId()).isEqualTo("10");
        assertThat(view.quoteId()).isEqualTo("20");
        assertThat(view.pgPaymentId()).isEqualTo("pay-test");
        assertThat(view.paymentId()).isNull();
        assertThat(view.pgCheckout()).isEqualTo(
            new OrderView.PgCheckout("test-store", "test-channel")
        );
    }

    @Test
    void 운영자에게_확정_결제_ID를_반환한다() {
        mockOrder();
        Payment payment = mock(Payment.class);
        when(payment.getId()).thenReturn(99L);
        when(payments.findByOrderId(1L)).thenReturn(Optional.of(payment));

        OrderView view = service.getOrder(actor(Role.ADMIN), 1L);

        assertThat(view.paymentId()).isEqualTo("99");
        verifyNoInteractions(accounts, chatbots);
    }

    @Test
    void 타_고객_주문은_결제_정보를_읽기_전에_거절한다() {
        LoginUser actor = actor(Role.CLIENT);
        mockOrder();
        when(accounts.requireWorkspace(actor)).thenReturn(30L);
        doThrow(new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND))
            .when(chatbots).requireOwnedBot(10L, 30L);

        assertThatThrownBy(() -> service.getOrder(actor, 1L))
            .isInstanceOf(BusinessException.class)
            .hasMessage(CommonErrorCode.RESOURCE_NOT_FOUND.message());

        verifyNoInteractions(payments);
    }

    @Test
    void 존재하지_않는_주문은_타_고객_주문과_같은_오류를_반환한다() {
        when(orders.findById(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getOrder(actor(Role.CLIENT), 1L))
            .isInstanceOf(BusinessException.class)
            .hasMessage(CommonErrorCode.RESOURCE_NOT_FOUND.message());

        verifyNoInteractions(accounts, chatbots, payments);
    }

    private LoginUser actor(Role role) {
        LoginUser actor = mock(LoginUser.class);
        when(actor.role()).thenReturn(role);
        return actor;
    }

    private void mockOrder() {
        PaymentOrder order = mock(PaymentOrder.class);
        when(order.getId()).thenReturn(1L);
        when(order.getBotId()).thenReturn(10L);
        when(order.getQuoteId()).thenReturn(20L);
        when(order.getKind()).thenReturn("PRODUCTION");
        when(order.getAmount()).thenReturn(15000L);
        when(order.getCurrency()).thenReturn("KRW");
        when(order.getPgPaymentId()).thenReturn("pay-test");
        when(order.getStatus()).thenReturn("CREATED");
        when(order.getExpiresAt()).thenReturn(Instant.parse("2026-12-16T01:30:00Z"));
        when(orders.findById(1L)).thenReturn(Optional.of(order));
    }
}
