package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ragdesk.platform.application.dto.PayableQuote;
import com.ragdesk.platform.application.service.ProductionPaymentWorkSignalService;
import com.ragdesk.platform.application.service.QuotePaymentAccessService;
import com.ragdesk.platform.application.service.QuotePaymentAccessService.OrderSource;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.error.PaymentErrorCode;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PaymentOrderServiceTest {

    private static final Instant NOW =
        Instant.parse("2026-12-16T01:00:00Z");

    private final QuotePaymentAccessService quoteAccess =
        mock(QuotePaymentAccessService.class);

    private final ProductionPaymentQueryService paymentQuery =
        mock(ProductionPaymentQueryService.class);

    private final PaymentOrderRepository orders =
        mock(PaymentOrderRepository.class);

    private final ProductionPaymentWorkSignalService workSignalService =
        mock(ProductionPaymentWorkSignalService.class);

    private final LoginUser actor = mock(LoginUser.class);

    private final PaymentOrderService service = new PaymentOrderService(
        quoteAccess,
        paymentQuery,
        orders,
        Clock.fixed(NOW, ZoneOffset.UTC),
        workSignalService
    );

    @BeforeEach
    void setUp() {
        when(quoteAccess.prepareQuoteOrder(actor, 20L)).thenReturn(
            new OrderSource(
                10L,
                new PayableQuote(20L, 30L, 15000L, "KRW")
            )
        );
    }

    @Test
    void 검증된_견적을_기준으로_제작_주문을_저장한다() {
        when(orders.save(any(PaymentOrder.class)))
            .thenAnswer(invocation -> invocation.getArgument(0));

        PaymentOrder order = service.createQuoteOrder(actor, 20L);

        assertThat(order.getBotId()).isEqualTo(10L);
        assertThat(order.getQuoteId()).isEqualTo(20L);
        assertThat(order.getKind()).isEqualTo("PRODUCTION");
        assertThat(order.getAmount()).isEqualTo(15000L);
        assertThat(order.getCurrency()).isEqualTo("KRW");
        assertThat(order.getPgPaymentId()).startsWith("pay-");
        assertThat(order.getPendingSlot()).isEqualTo(1);
        assertThat(order.getExpiresAt())
            .isEqualTo(NOW.plusSeconds(1800));

        verify(orders).expireUnstartedQuoteOrders(20L, NOW);
        verify(workSignalService).appendPaymentChangedSignal(20L, 10L);
    }

    @Test
    void 제작_작업에_미확정_주문이_있으면_신규_주문을_저장하지_않는다() {
        when(paymentQuery.hasUnresolvedOrder(30L)).thenReturn(true);

        assertThatThrownBy(() -> service.createQuoteOrder(actor, 20L))
            .isInstanceOf(BusinessException.class)
            .hasMessage(PaymentErrorCode.PAYMENT_PENDING.message());

        verify(orders).expireUnstartedQuoteOrders(20L, NOW);
        verify(orders, never()).save(any(PaymentOrder.class));
        verifyNoInteractions(workSignalService);
    }
}
