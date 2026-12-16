package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.external.payment.PgPayment;
import com.ragdesk.platform.global.external.payment.PgStatus;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import com.ragdesk.platform.payment.repository.PaymentRepository;
import com.ragdesk.platform.token.TokenTestFixture;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
class PaymentConfirmationTxIntegrationTest {

    private static final Instant CREATED_AT = Instant.now().truncatedTo(ChronoUnit.MICROS);

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PaymentOrderRepository orders;

    @Autowired
    private PaymentRepository payments;

    @Autowired
    private PaymentConfirmationTx confirmation;

    private TokenTestFixture customer;

    @BeforeEach
    void setUp() {
        customer = TokenTestFixture.create(jdbc);
    }

    @Test
    void 충전_결제를_두번_확정해도_결제와_지급은_한번만_반영된다() {
        PaymentOrder order = saveOrder(CREATED_AT.plusSeconds(1));
        PgPayment lookup = success(order, "tx-" + UUID.randomUUID());

        Long paymentId = confirmation.confirm(order.getId(), lookup, lookup).orElseThrow();
        assertThat(confirmation.confirm(order.getId(), lookup, null)).contains(paymentId);

        assertThat(payments.findByOrderId(order.getId()).orElseThrow().getPgTransactionId())
            .isEqualTo(lookup.pgTransactionId());
        assertThat(order.getStatus()).isEqualTo("PAID");
        assertThat(order.getPendingSlot()).isNull();

        Long lotCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM token_lots WHERE payment_id = ?", Long.class, paymentId
        );
        assertThat(lotCount).isEqualTo(1L);
    }

    @Test
    void 승인_시작_기록이_없으면_PG가_성공해도_확정하지_않는다() {
        PaymentOrder order = saveOrder(null);

        assertThat(confirmation.confirm(order.getId(), success(order, "tx-no-start"), null))
            .isEmpty();
        assertThat(payments.findByOrderId(order.getId())).isEmpty();
        assertThat(order.getPendingSlot()).isEqualTo(1);
    }

    @Test
    void 승인_응답과_조회_결과의_거래_ID가_다르면_확정하지_않는다() {
        PaymentOrder order = saveOrder(CREATED_AT.plusSeconds(1));

        assertThat(confirmation.confirm(
            order.getId(), success(order, "tx-from-lookup"), success(order, "tx-from-approval")
        )).isEmpty();
        assertThat(payments.findByOrderId(order.getId())).isEmpty();
        assertThat(order.getStatus()).isEqualTo("PENDING");
        assertThat(order.getPendingSlot()).isEqualTo(1);
    }

    @ParameterizedTest(name = "{0} 불일치")
    @ValueSource(strings = {"paymentId", "amount", "currency"})
    void PG_조회_정보가_주문과_일치하지_않으면_확정하지_않는다(String mismatchedField) {
        PaymentOrder order = saveOrder(CREATED_AT.plusSeconds(1));
        PgPayment lookup = new PgPayment(
            "paymentId".equals(mismatchedField) ? "another-payment" : order.getPgPaymentId(),
            PgStatus.SUCCEEDED,
            "amount".equals(mismatchedField) ? order.getAmount() + 1 : order.getAmount(),
            "currency".equals(mismatchedField) ? "USD" : order.getCurrency(),
            "tx-" + UUID.randomUUID(),
            CREATED_AT.plusSeconds(2)
        );

        assertThat(confirmation.confirm(order.getId(), lookup, null)).isEmpty();
        orders.flush();

        assertThat(payments.findByOrderId(order.getId())).isEmpty();
        assertThat(jdbc.queryForObject(
            "SELECT status FROM payment_orders WHERE id = ?", String.class, order.getId()
        )).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject(
            "SELECT pending_slot FROM payment_orders WHERE id = ?", Integer.class, order.getId()
        )).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT COUNT(*)
            FROM token_lots lot
            JOIN token_wallets wallet ON wallet.id = lot.wallet_id
            WHERE wallet.bot_id = ?
            """, Long.class, order.getBotId())).isZero();
    }

    private PaymentOrder saveOrder(Instant approvalTime) {
        PaymentOrder order = PaymentOrder.create(
            customer.botId, null, "TOKEN", 10000L, "KRW",
            "pay-" + UUID.randomUUID(), 500, "토큰 500개", CREATED_AT
        );
        if (approvalTime != null) {
            order.startApproval(approvalTime);
        }
        return orders.saveAndFlush(order);
    }

    private PgPayment success(PaymentOrder order, String transactionId) {
        return new PgPayment(
            order.getPgPaymentId(), PgStatus.SUCCEEDED, order.getAmount(),
            order.getCurrency(), transactionId, CREATED_AT.plusSeconds(2)
        );
    }
}
