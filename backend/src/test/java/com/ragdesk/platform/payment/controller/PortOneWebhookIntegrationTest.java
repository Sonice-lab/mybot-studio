package com.ragdesk.platform.payment.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.external.payment.FakePaymentGateway;
import com.ragdesk.platform.global.external.payment.PgPayment;
import com.ragdesk.platform.global.external.payment.PgStatus;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import com.ragdesk.platform.payment.repository.PaymentRepository;
import com.ragdesk.platform.payment.repository.PgEventRepository;
import com.ragdesk.platform.token.TokenTestFixture;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class PortOneWebhookIntegrationTest {

    private static final String URL = "/api/v1/webhooks/portone";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private FakePaymentGateway gateway;

    @Autowired
    private PaymentOrderRepository orders;

    @Autowired
    private PaymentRepository payments;

    @Autowired
    private PgEventRepository events;

    private TokenTestFixture customer;
    private Long orderId;
    private String paymentId;

    @BeforeEach
    void setUp() {
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            customer = TokenTestFixture.create(jdbc);
            paymentId = "pay-" + UUID.randomUUID();
            Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
            PaymentOrder order = PaymentOrder.create(
                customer.botId, null, "TOKEN", 10000L, "KRW",
                paymentId, 500, "토큰 500개", now
            );
            order.startApproval(now);
            orderId = orders.saveAndFlush(order).getId();
        });
    }

    @AfterEach
    void tearDown() {
        if (customer != null) {
            new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
                jdbc.update("DELETE FROM pg_events WHERE order_id = ?", orderId);
                customer.delete();
            });
        }
    }

    @Test
    void 중복과_역순_이벤트가_도착해도_결제와_충전_묶음은_한건이다() throws Exception {
        recordSuccess();
        String paidEvent = UUID.randomUUID().toString();

        receive(paidEvent, "Transaction.Paid", FakePaymentGateway.VALID_SIGNATURE)
            .andExpect(status().isNoContent());
        Long confirmedPaymentId = payments.findByOrderId(orderId).orElseThrow().getId();

        receive(paidEvent, "Transaction.Paid", FakePaymentGateway.VALID_SIGNATURE)
            .andExpect(status().isNoContent());
        receive(UUID.randomUUID().toString(), "Transaction.Failed", FakePaymentGateway.VALID_SIGNATURE)
            .andExpect(status().isNoContent());

        assertThat(events.findByProviderEventKey(paidEvent).orElseThrow().getStatus())
            .isEqualTo("PROCESSED");
        assertThat(payments.findByOrderId(orderId).orElseThrow().getId())
            .isEqualTo(confirmedPaymentId);
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM token_lots WHERE payment_id = ?", Long.class, confirmedPaymentId
        )).isEqualTo(1L);
    }

    @Test
    void 잘못된_서명은_이벤트와_결제_기록을_남기지_않는다() throws Exception {
        recordSuccess();
        String eventKey = UUID.randomUUID().toString();

        receive(eventKey, "Transaction.Paid", "wrong-signature")
            .andExpect(status().isBadRequest());

        assertThat(events.findByProviderEventKey(eventKey)).isEmpty();
        assertThat(payments.findByOrderId(orderId)).isEmpty();
    }

    @Test
    void PG_미확정이면_503을_반환하고_같은_이벤트를_다시_처리할_수_있다() throws Exception {
        String eventKey = UUID.randomUUID().toString();

        receive(eventKey, "Transaction.Paid", FakePaymentGateway.VALID_SIGNATURE)
            .andExpect(status().isServiceUnavailable());

        assertThat(events.findByProviderEventKey(eventKey).orElseThrow().getStatus())
            .isEqualTo("FAILED");
        assertThat(orders.findById(orderId).orElseThrow().getPendingSlot()).isEqualTo(1);
        assertThat(payments.findByOrderId(orderId)).isEmpty();

        recordSuccess();
        receive(eventKey, "Transaction.Paid", FakePaymentGateway.VALID_SIGNATURE)
            .andExpect(status().isNoContent());

        assertThat(events.findByProviderEventKey(eventKey).orElseThrow().getStatus())
            .isEqualTo("PROCESSED");
        assertThat(payments.findByOrderId(orderId)).isPresent();
    }

    private void recordSuccess() {
        gateway.setPayment(new PgPayment(
            paymentId, PgStatus.SUCCEEDED, 10000L, "KRW",
            "tx-" + paymentId, Instant.now().truncatedTo(ChronoUnit.MICROS)
        ));
    }

    private ResultActions receive(String eventKey, String type, String signature) throws Exception {
        return mvc.perform(post(URL)
            .header("webhook-id", eventKey)
            .header("webhook-timestamp", Long.toString(Instant.now().getEpochSecond()))
            .header("webhook-signature", signature)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"type":"%s","data":{"paymentId":"%s"}}
                """.formatted(type, paymentId)));
    }
}
