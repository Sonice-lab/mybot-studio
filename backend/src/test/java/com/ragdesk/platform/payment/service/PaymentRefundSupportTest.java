package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.payment.ProductionPaymentFixture;
import com.ragdesk.platform.payment.service.PaymentRefundSupport.RefundablePayment;
import com.ragdesk.platform.token.TokenTestFixture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// #31 계약 A (결제 → 환불 신청용 정보)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class PaymentRefundSupportTest {

    @Autowired
    private PaymentRefundSupport support;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void 제작_결제는_금액과_연결된_제작_작업을_돌려준다() {
        TokenTestFixture bot = TokenTestFixture.create(jdbc);
        long paymentId = ProductionPaymentFixture.create(jdbc, bot.botId, 15000);

        assertThat(support.findBotId(paymentId)).contains(bot.botId);

        RefundablePayment payment = support.findRefundablePayment(paymentId).orElseThrow();
        assertThat(payment.botId()).isEqualTo(bot.botId);
        assertThat(payment.orderKind()).isEqualTo("PRODUCTION");
        assertThat(payment.status()).isEqualTo("PAID");
        assertThat(payment.amount()).isEqualTo(15000);
        assertThat(payment.refundedAmount()).isZero();
        assertThat(payment.refundableAmount()).isEqualTo(15000);
        assertThat(payment.jobId()).isNotNull();
        assertThat(payment.jobKind()).isEqualTo("INITIAL");
        assertThat(payment.jobStatus()).isEqualTo("COMPLETED");
    }

    @Test
    void 충전_결제는_제작_작업_없이_돌려준다() {
        TokenTestFixture bot = TokenTestFixture.create(jdbc);
        long paymentId = bot.createPayment("pay-token-" + bot.botId);

        RefundablePayment payment = support.findRefundablePayment(paymentId).orElseThrow();
        assertThat(payment.orderKind()).isEqualTo("TOKEN");
        assertThat(payment.jobId()).isNull();
        assertThat(payment.jobKind()).isNull();
    }

    @Test
    void 없는_결제는_비어_있다() {
        assertThat(support.findBotId(Long.MAX_VALUE)).isEmpty();
        assertThat(support.findRefundablePayment(Long.MAX_VALUE)).isEmpty();
    }

    // 잠금 읽기라 호출자 트랜잭션 안에서만 의미가 있음 → 밖에서 부르면 바로 거절
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void 트랜잭션_밖에서_결제_행_잠금을_부르면_거절한다() {
        assertThatThrownBy(() -> support.findRefundablePayment(1L))
            .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void 전액_환불은_REFUNDED로_바꾸고_환불액을_더한다() {
        TokenTestFixture bot = TokenTestFixture.create(jdbc);
        long paymentId = ProductionPaymentFixture.create(jdbc, bot.botId, 15000);

        support.applyRefund(paymentId, 15000);

        assertThat(paymentRow(paymentId)).isEqualTo("REFUNDED:15000");
    }

    @Test
    void 일부_환불은_PARTIALLY_REFUNDED이고_나머지까지_환불하면_REFUNDED다() {
        TokenTestFixture bot = TokenTestFixture.create(jdbc);
        long paymentId = ProductionPaymentFixture.create(jdbc, bot.botId, 15000);

        support.applyRefund(paymentId, 5000);
        assertThat(paymentRow(paymentId)).isEqualTo("PARTIALLY_REFUNDED:5000");

        support.applyRefund(paymentId, 10000);
        assertThat(paymentRow(paymentId)).isEqualTo("REFUNDED:15000");
    }

    @Test
    void 결제_금액을_넘는_환불은_거절하고_아무것도_바꾸지_않는다() {
        TokenTestFixture bot = TokenTestFixture.create(jdbc);
        long paymentId = ProductionPaymentFixture.create(jdbc, bot.botId, 15000);
        support.applyRefund(paymentId, 10000);

        assertThatThrownBy(() -> support.applyRefund(paymentId, 6000))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> support.applyRefund(paymentId, 0))
            .isInstanceOf(IllegalArgumentException.class);

        assertThat(paymentRow(paymentId)).isEqualTo("PARTIALLY_REFUNDED:10000");
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void 트랜잭션_밖에서_환불_반영을_부르면_거절한다() {
        assertThatThrownBy(() -> support.applyRefund(1L, 1000))
            .isInstanceOf(IllegalTransactionStateException.class);
    }

    private String paymentRow(long paymentId) {
        return jdbc.queryForObject("SELECT CONCAT(status, ':', refunded_amount) FROM payments WHERE id = ?",
            String.class, paymentId);
    }
}
