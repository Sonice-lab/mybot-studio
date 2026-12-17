package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.payment.ProductionPaymentFixture;
import com.ragdesk.platform.payment.dto.PaymentView;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import com.ragdesk.platform.token.TokenTestFixture;
import java.time.Instant;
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
class PaymentViewServiceIntegrationTest {

    @Autowired
    private PaymentViewService service;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private RefundRequestRepository refundRequests;

    @Test
    void allowsCompletedInitialProductionAndReturnsStoredPaymentFields() {
        var owner = TokenTestFixture.create(jdbc);
        long paymentId = ProductionPaymentFixture.create(jdbc, owner.botId, 15000);
        jdbc.update("""
            update payment_orders
            set product_name = ?
            where id = (select order_id from payments where id = ?)
            """, "주문 당시 제작 상품명", paymentId);

        var view = assertListAndDetailMatch(owner, paymentId);

        assertThat(view.id()).isEqualTo(Long.toString(paymentId));
        assertThat(view.botId()).isEqualTo(Long.toString(owner.botId));
        assertThat(view.kind()).isEqualTo("PRODUCTION");
        assertThat(view.productName()).isEqualTo("주문 당시 제작 상품명");
        assertThat(view.amount()).isEqualTo(15000L);
        assertThat(view.refundedAmount()).isZero();
        assertThat(view.refundEligible()).isTrue();
        assertThat(view.refundIneligibleReason()).isNull();
    }

    @Test
    void returnsTheSameBlockingReasonWhenARefundHasAlreadyBeenRequested() {
        var owner = TokenTestFixture.create(jdbc);
        long paymentId = ProductionPaymentFixture.create(jdbc, owner.botId, 15000);
        Long jobId = jdbc.queryForObject(
            "select id from production_jobs where paid_payment_id = ?", Long.class, paymentId);

        refundRequests.saveAndFlush(RefundRequest.requestByCustomer(
            owner.botId, jobId, owner.memberId, RefundKind.INITIAL,
            "고객 환불 신청", "query-test:" + UUID.randomUUID(), Instant.now()
        ));

        var view = assertListAndDetailMatch(owner, paymentId);

        assertThat(view.refundEligible()).isFalse();
        assertThat(view.refundIneligibleReason())
            .isEqualTo("REFUND_REQUEST_BLOCKS_APPLICATION");
    }

    @Test
    void rejectsTokenPaymentEvenWhenItHasARefundableBalance() {
        var owner = TokenTestFixture.create(jdbc);
        long paymentId = owner.createPayment("query-token-" + UUID.randomUUID());

        var view = assertListAndDetailMatch(owner, paymentId);

        assertThat(view.amount()).isGreaterThan(view.refundedAmount());
        assertThat(view.refundEligible()).isFalse();
        assertThat(view.refundIneligibleReason()).isEqualTo("UNSUPPORTED_PAYMENT_KIND");
    }

    @Test
    void returnsTheStoredRefundAmountAndNoBalanceReasonForAFullRefund() {
        var owner = TokenTestFixture.create(jdbc);
        long paymentId = ProductionPaymentFixture.create(jdbc, owner.botId, 15000);
        jdbc.update("""
            update payments
            set refunded_amount = amount, status = 'REFUNDED'
            where id = ?
            """, paymentId);

        var view = assertListAndDetailMatch(owner, paymentId);

        assertThat(view.status()).isEqualTo("REFUNDED");
        assertThat(view.refundedAmount()).isEqualTo(15000L);
        assertThat(view.refundEligible()).isFalse();
        assertThat(view.refundIneligibleReason()).isEqualTo("NO_REFUNDABLE_BALANCE");
    }

    private PaymentView assertListAndDetailMatch(TokenTestFixture owner, long paymentId) {
        var customer = new LoginUser(owner.memberId, Role.CLIENT);
        var detail = service.getPayment(customer, paymentId);
        var list = service.listPayments(customer, null, 30);

        assertThat(list.items()).containsExactly(detail);
        return detail;
    }
}
