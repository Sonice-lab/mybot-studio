package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.global.external.payment.PgPayment;
import com.ragdesk.platform.global.external.payment.PgStatus;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import com.ragdesk.platform.payment.repository.PaymentRepository;
import com.ragdesk.platform.token.TokenTestFixture;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, PaymentApprovalBoundaryIntegrationTest.FixedClock.class})
@ActiveProfiles("test")
class PaymentApprovalBoundaryIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-16T01:00:00Z");
    private static final String TOKEN = "boundary-token";
    private static final String TOKEN_BODY = "{\"paymentToken\":\"boundary-token\"}";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private PaymentOrderRepository orders;

    @Autowired
    private PaymentRepository payments;

    @MockitoBean(name = "fakePaymentGateway")
    private PaymentGateway gateway;

    private TransactionTemplate transaction;
    private TokenTestFixture customer;
    private Long orderId;
    private String pgPaymentId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> customer = TokenTestFixture.create(jdbc));
        pgPaymentId = "pay-" + UUID.randomUUID();
    }

    @AfterEach
    void tearDown() {
        if (customer == null) {
            return;
        }

        transaction.executeWithoutResult(status -> {
            if (orderId != null) {
                jdbc.update("DELETE FROM pg_events WHERE order_id = ?", orderId);
            }
            customer.delete();
        });
    }

    @Test
    void 주문_만료_시각과_같으면_신규_승인을_시작한다() throws Exception {
        saveOrder(NOW.minusSeconds(1800), null);
        PgPayment result = result(PgStatus.PENDING);
        when(gateway.confirm(pgPaymentId, 10000L, TOKEN)).thenReturn(result);
        when(gateway.getPayment(pgPaymentId)).thenReturn(result);

        confirm(TOKEN_BODY)
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.data.status").value("PENDING"));

        PaymentOrder order = readOrder();
        assertThat(order.getExpiresAt()).isEqualTo(NOW);
        assertThat(order.getApprovalCommittedAt()).isEqualTo(NOW);
        assertThat(order.getPendingSlot()).isEqualTo(1);
        verify(gateway).confirm(pgPaymentId, 10000L, TOKEN);
    }

    @Test
    void 주문_만료_시각을_1마이크로초_지나면_신규_승인을_시작하지_않는다() throws Exception {
        saveOrder(NOW.minusSeconds(1800).minus(1, ChronoUnit.MICROS), null);

        confirm(TOKEN_BODY).andExpect(status().isConflict());

        PaymentOrder order = readOrder();
        assertThat(order.getExpiresAt()).isEqualTo(NOW.minus(1, ChronoUnit.MICROS));
        assertThat(order.getApprovalCommittedAt()).isNull();
        verifyNoInteractions(gateway);
    }

    @Test
    void 만료된_UNKNOWN_주문은_승인을_호출하지_않고_슬롯을_유지한다() throws Exception {
        Instant startedAt = NOW.minusSeconds(3500);
        saveOrder(NOW.minusSeconds(3600), startedAt);
        jdbc.update("UPDATE payment_orders SET status = 'UNKNOWN' WHERE id = ?", orderId);
        when(gateway.getPayment(pgPaymentId)).thenReturn(result(PgStatus.PENDING));

        confirm("{}")
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.data.status").value("UNKNOWN"));

        PaymentOrder order = readOrder();
        assertThat(order.getApprovalCommittedAt()).isEqualTo(startedAt);
        assertThat(order.getPendingSlot()).isEqualTo(1);
        verify(gateway).getPayment(pgPaymentId);
        verify(gateway, never()).confirm(pgPaymentId, 10000L, TOKEN);
    }

    @Test
    void 주문이_만료됐어도_유효한_승인_시작이_있으면_늦은_성공을_확정한다() throws Exception {
        saveOrder(NOW.minusSeconds(3600), NOW.minusSeconds(3500));
        when(gateway.getPayment(pgPaymentId)).thenReturn(new PgPayment(
            pgPaymentId, PgStatus.SUCCEEDED, 10000L, "KRW", "tx-" + pgPaymentId, NOW
        ));

        confirm("{}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("PAID"));

        assertThat(payments.findByOrderId(orderId)).isPresent();
        assertThat(readOrder().getPendingSlot()).isNull();
        verify(gateway, never()).confirm(pgPaymentId, 10000L, TOKEN);
    }

    @Test
    void 고객_확정_요청에서_PG_확정_실패를_확인하면_주문을_종료한다() throws Exception {
        saveOrder(NOW.minusSeconds(60), null);
        PgPayment failure = result(PgStatus.FAILED);
        when(gateway.confirm(pgPaymentId, 10000L, TOKEN)).thenReturn(failure);
        when(gateway.getPayment(pgPaymentId)).thenReturn(failure);

        confirm(TOKEN_BODY).andExpect(status().isConflict());

        assertFailedWithoutPayment();
        verify(gateway).confirm(pgPaymentId, 10000L, TOKEN);
    }

    @Test
    void 실패_웹훅도_같은_실패_전이를_적용한다() throws Exception {
        saveOrder(NOW.minusSeconds(60), NOW.minusSeconds(30));
        when(gateway.verifyWebhook(anyString(), anyMap())).thenReturn(true);
        when(gateway.getPayment(pgPaymentId)).thenReturn(result(PgStatus.FAILED));

        mvc.perform(post("/api/v1/webhooks/portone")
                .header("webhook-id", UUID.randomUUID().toString())
                .header("webhook-signature", "test-signature")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"type":"Transaction.Failed","data":{"paymentId":"%s"}}
                    """.formatted(pgPaymentId)))
            .andExpect(status().isNoContent());

        assertFailedWithoutPayment();
        verify(gateway, never()).confirm(pgPaymentId, 10000L, TOKEN);
    }

    @Test
    void 다른_결제의_실패_응답은_미확정_주문을_종료하지_않는다() throws Exception {
        saveOrder(NOW.minusSeconds(60), NOW.minusSeconds(30));
        when(gateway.getPayment(pgPaymentId))
            .thenReturn(new PgPayment("unrelated-payment", PgStatus.FAILED, 0, "KRW"));

        confirm("{}").andExpect(status().isConflict());

        assertThat(readOrder().getStatus()).isEqualTo("PENDING");
        assertThat(readOrder().getPendingSlot()).isEqualTo(1);
        assertThat(payments.findByOrderId(orderId)).isEmpty();
    }

    private void saveOrder(Instant createdAt, Instant approvalStartedAt) {
        orderId = transaction.execute(status -> {
            PaymentOrder order = PaymentOrder.create(
                customer.botId, null, "TOKEN", 10000L, "KRW",
                pgPaymentId, 500, "토큰 500개", createdAt
            );
            if (approvalStartedAt != null) {
                order.startApproval(approvalStartedAt);
            }
            return orders.saveAndFlush(order).getId();
        });
    }

    private PaymentOrder readOrder() {
        return orders.findById(orderId).orElseThrow();
    }

    private PgPayment result(PgStatus status) {
        return new PgPayment(pgPaymentId, status, 10000L, "KRW");
    }

    private ResultActions confirm(String body) throws Exception {
        return mvc.perform(post("/api/v1/payment-orders/{orderId}/confirm", orderId)
            .with(csrf())
            .header("X-Dev-User-Id", Long.toString(customer.memberId))
            .header("X-Dev-Role", "CLIENT")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
    }

    private void assertFailedWithoutPayment() {
        PaymentOrder order = readOrder();
        assertThat(order.getStatus()).isEqualTo("FAILED");
        assertThat(order.getPendingSlot()).isNull();
        assertThat(order.getApprovalCommittedAt()).isNotNull();
        assertThat(payments.findByOrderId(orderId)).isEmpty();
    }

    @TestConfiguration
    static class FixedClock {

        @Bean
        @Primary
        Clock paymentApprovalBoundaryClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
