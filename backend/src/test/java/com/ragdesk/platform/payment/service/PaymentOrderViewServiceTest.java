package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.account.service.MemberProfile;
import com.ragdesk.platform.application.service.QuotePaymentAccessService;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PaymentOrderViewServiceTest {

    private final PaymentOrderRepository orders = mock(PaymentOrderRepository.class);
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final AccountService accounts = mock(AccountService.class);
    private final ChatbotService chatbots = mock(ChatbotService.class);
    private final QuotePaymentAccessService quoteAccess = mock(QuotePaymentAccessService.class);
    private final PaymentOrderViewService service = new PaymentOrderViewService(
        orders, payments, accounts, chatbots, quoteAccess, "test-store", "test-channel"
    );

    @Test
    void 소유_고객에게_주문과_공개_결제창_설정을_반환한다() {
        LoginUser actor = actor(Role.CLIENT);
        mockOrder();
        when(accounts.requireWorkspace(actor)).thenReturn(30L);
        when(payments.findByOrderId(1L)).thenReturn(Optional.empty());

        OrderView view = service.getOrder(actor, 1L);

        verify(accounts).requireWorkspace(actor);
        verify(chatbots).requireOwnedBot(10L, 30L);
        assertThat(view.id()).isEqualTo("1");
        assertThat(view.botId()).isEqualTo("10");
        assertThat(view.quoteId()).isEqualTo("20");
        assertThat(view.pgPaymentId()).isEqualTo("pay-test");
        assertThat(view.paymentId()).isNull();
        assertThat(view.productionJobId()).isNull();
        assertThat(view.customerId()).isNull();
        assertThat(view.customerName()).isNull();
        assertThat(view.pgCheckout()).isEqualTo(
            new OrderView.PgCheckout("test-store", "test-channel")
        );
        verifyNoMoreInteractions(accounts, chatbots);
        verifyNoInteractions(quoteAccess);
    }

    @Test
    void 운영자에게_결제_ID와_제작_작업_ID와_고객_정보를_반환한다() {
        mockOrder();
        mockCustomer("테스트 고객");
        Payment payment = mock(Payment.class);
        when(payment.getId()).thenReturn(99L);
        when(payments.findByOrderId(1L)).thenReturn(Optional.of(payment));
        when(quoteAccess.findProductionJobId(20L)).thenReturn(Optional.of(12L));

        OrderView view = service.getOrder(actor(Role.ADMIN), 1L);

        assertThat(view.paymentId()).isEqualTo("99");
        assertThat(view.productionJobId()).isEqualTo("12");
        assertThat(view.customerId()).isEqualTo("14");
        assertThat(view.customerName()).isEqualTo("테스트 고객");

        verify(quoteAccess).findProductionJobId(20L);
        verify(chatbots).findWorkspaceId(10L);
        verify(accounts).requireWorkspaceOwnerId(30L);
        verify(accounts).findMemberProfiles(List.of(14L));
    }

    @Test
    void 제작_작업이_조회되지_않아도_고객_정보를_반환한다() {
        mockOrder();
        mockCustomer("테스트 고객");
        when(payments.findByOrderId(1L)).thenReturn(Optional.empty());
        when(quoteAccess.findProductionJobId(20L)).thenReturn(Optional.empty());

        OrderView view = service.getOrder(actor(Role.ADMIN), 1L);

        assertThat(view.id()).isEqualTo("1");
        assertThat(view.productionJobId()).isNull();
        assertThat(view.customerId()).isEqualTo("14");
        assertThat(view.customerName()).isEqualTo("테스트 고객");
    }

    @Test
    void 토큰_충전_주문도_고객_정보를_반환하고_제작_작업은_조회하지_않는다() {
        PaymentOrder order = mockOrder();
        when(order.getKind()).thenReturn("TOKEN");
        when(order.getQuoteId()).thenReturn(null);
        when(payments.findByOrderId(1L)).thenReturn(Optional.empty());
        mockCustomer("토큰 고객");

        OrderView view = service.getOrder(actor(Role.ADMIN), 1L);

        assertThat(view.kind()).isEqualTo("TOKEN");
        assertThat(view.quoteId()).isNull();
        assertThat(view.productionJobId()).isNull();
        assertThat(view.customerId()).isEqualTo("14");
        assertThat(view.customerName()).isEqualTo("토큰 고객");
        verifyNoInteractions(quoteAccess);
    }

    @Test
    void 고객명이_없으면_고객_ID만_반환한다() {
        mockOrder();
        mockCustomer(null);
        when(payments.findByOrderId(1L)).thenReturn(Optional.empty());

        OrderView view = service.getOrder(actor(Role.ADMIN), 1L);

        assertThat(view.customerId()).isEqualTo("14");
        assertThat(view.customerName()).isNull();
    }

    @Test
    void 회원_프로필이_조회되지_않아도_주문과_고객_ID를_반환한다() {
        mockOrder();
        when(chatbots.findWorkspaceId(10L)).thenReturn(30L);
        when(accounts.requireWorkspaceOwnerId(30L)).thenReturn(14L);
        when(accounts.findMemberProfiles(List.of(14L))).thenReturn(Map.of());
        when(payments.findByOrderId(1L)).thenReturn(Optional.empty());

        OrderView view = service.getOrder(actor(Role.ADMIN), 1L);

        assertThat(view.id()).isEqualTo("1");
        assertThat(view.customerId()).isEqualTo("14");
        assertThat(view.customerName()).isNull();
    }

    @Test
    void 주문_생성_응답에는_운영자용_연결_정보를_포함하지_않는다() {
        PaymentOrder order = mockOrder();

        OrderView view = service.createdOrder(order);

        assertThat(view.id()).isEqualTo("1");
        assertThat(view.productionJobId()).isNull();
        assertThat(view.customerId()).isNull();
        assertThat(view.customerName()).isNull();
        verifyNoInteractions(accounts, chatbots, quoteAccess);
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

        verify(accounts).requireWorkspace(actor);
        verify(chatbots).requireOwnedBot(10L, 30L);
        verifyNoMoreInteractions(accounts, chatbots);
        verifyNoInteractions(payments, quoteAccess);
    }

    @Test
    void 존재하지_않는_주문은_타_고객_주문과_같은_오류를_반환한다() {
        when(orders.findById(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getOrder(actor(Role.CLIENT), 1L))
            .isInstanceOf(BusinessException.class)
            .hasMessage(CommonErrorCode.RESOURCE_NOT_FOUND.message());

        verifyNoInteractions(accounts, chatbots, payments, quoteAccess);
    }

    private LoginUser actor(Role role) {
        LoginUser actor = mock(LoginUser.class);
        when(actor.role()).thenReturn(role);
        return actor;
    }

    private void mockCustomer(String name) {
        when(chatbots.findWorkspaceId(10L)).thenReturn(30L);
        when(accounts.requireWorkspaceOwnerId(30L)).thenReturn(14L);
        when(accounts.findMemberProfiles(List.of(14L)))
            .thenReturn(Map.of(14L, new MemberProfile(name, Role.CLIENT)));
    }

    private PaymentOrder mockOrder() {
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
        return order;
    }
}
