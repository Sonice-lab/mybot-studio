package com.ragdesk.platform.payment.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.payment.entity.Payment;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.entity.PgEvent;
import com.ragdesk.platform.token.TokenTestFixture;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class PaymentMappingTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PaymentOrderRepository orderRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PgEventRepository eventRepository;

    @Test
    void 결제_주문과_확정_결제와_웹훅_기록을_조회한다() {
        TokenTestFixture fixture = TokenTestFixture.create(jdbc);
        String pgPaymentId = "payment-map-" + UUID.randomUUID();
        long paymentId = fixture.createPayment(pgPaymentId);

        PaymentOrder order = orderRepository.findByPgPaymentId(pgPaymentId).orElseThrow();

        assertThat(order.getBotId()).isEqualTo(fixture.botId);
        assertThat(order.getKind()).isEqualTo("TOKEN");
        assertThat(order.getAmount()).isEqualTo(5000L);
        assertThat(order.getCurrency()).isEqualTo("KRW");
        assertThat(order.getTokenQuantity()).isEqualTo(50);
        assertThat(order.getPendingSlot()).isNull();
        assertThat(order.getApprovalCommittedAt()).isNull();

        Payment payment = paymentRepository.findByOrderId(order.getId()).orElseThrow();

        assertThat(payment.getId()).isEqualTo(paymentId);
        assertThat(payment.getStatus()).isEqualTo("PAID");
        assertThat(payment.getAmount()).isEqualTo(5000L);
        assertThat(payment.getRefundedAmount()).isZero();
        assertThat(payment.getPgTransactionId()).isNull();

        String eventKey = "payment-event-" + UUID.randomUUID();
        jdbc.update("""
                INSERT INTO pg_events (order_id, provider_event_key, event_type, status, received_at)
                VALUES (?, ?, 'Transaction.Paid', 'RECEIVED', CURRENT_TIMESTAMP(6))
                """, order.getId(), eventKey);

        PgEvent event = eventRepository.findByProviderEventKey(eventKey).orElseThrow();

        assertThat(event.getOrderId()).isEqualTo(order.getId());
        assertThat(event.getEventType()).isEqualTo("Transaction.Paid");
        assertThat(event.getStatus()).isEqualTo("RECEIVED");
        assertThat(event.getReceivedAt()).isNotNull();
        assertThat(event.getProcessedAt()).isNull();
    }
}
