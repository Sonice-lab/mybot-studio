package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.payment.ProductionPaymentFixture;
import com.ragdesk.platform.payment.dto.PaymentView;
import com.ragdesk.platform.payment.refund.RefundErrorCode;
import com.ragdesk.platform.payment.refund.entity.RefundItem;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.payment.refund.repository.RefundItemRepository;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import com.ragdesk.platform.payment.refund.service.RefundApplyService;
import com.ragdesk.platform.token.TokenTestFixture;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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

    @Autowired
    private RefundItemRepository refundItems;

    @Autowired
    private RefundApplyService refundApplyService;

    @Autowired
    private com.ragdesk.platform.chatbot.service.ChatbotService chatbotService;

    @Autowired
    private com.ragdesk.platform.token.service.TokenGrantService grantService;

    @Autowired
    private jakarta.persistence.EntityManager entityManager;

    @Test
    void allowsUnusedGrantedTokenPayment() {
        var owner = TokenTestFixture.create(jdbc);
        long paymentId = owner.createPayment("query-token-lot-" + UUID.randomUUID());
        chatbotService.lockBot(owner.botId);
        grantService.grantPurchased(owner.botId, paymentId, 50);

        var view = assertListAndDetailMatch(owner, paymentId);

        assertThat(view.refundEligible()).isTrue();
        assertThat(view.refundIneligibleReason()).isNull();
    }

    @Test
    void rejectsPartlyUsedTokenPayment() {
        var owner = TokenTestFixture.create(jdbc);
        long paymentId = owner.createPayment("query-token-used-" + UUID.randomUUID());
        chatbotService.lockBot(owner.botId);
        grantService.grantPurchased(owner.botId, paymentId, 50);
        jdbc.update("UPDATE token_lots SET available = 49, used = 1 WHERE payment_id = ?", paymentId);
        entityManager.clear(); // 지급 때 캐시에 올라간 묶음 대신 DB 값을 읽게 함

        var view = assertListAndDetailMatch(owner, paymentId);

        assertThat(view.refundEligible()).isFalse();
        assertThat(view.refundIneligibleReason()).isEqualTo("TOKENS_USED");
    }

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

    @ParameterizedTest
    @EnumSource(value = RefundStatus.class, names = {"REQUESTED", "FAILED", "UNKNOWN"})
    void blocksRefundInListDetailAndApplication(RefundStatus existingStatus) {
        var owner = TokenTestFixture.create(jdbc);
        long paymentId = ProductionPaymentFixture.create(jdbc, owner.botId, 15000);
        saveExistingRefund(owner, paymentId, existingStatus);

        var view = assertListAndDetailMatch(owner, paymentId);

        assertThat(view.refundEligible()).isFalse();
        assertThat(view.refundIneligibleReason())
            .isEqualTo("REFUND_REQUEST_BLOCKS_APPLICATION");

        var customer = new LoginUser(owner.memberId, Role.CLIENT);
        assertThatThrownBy(() -> refundApplyService.apply(customer, paymentId, "환불 재신청"))
            .isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.errorCode())
                    .isEqualTo(RefundErrorCode.REFUND_NOT_ELIGIBLE));
    }

    @ParameterizedTest
    @EnumSource(value = RefundStatus.class, names = {"REJECTED", "CANCELED"})
    void allowsRefundReapplicationAfterTheExistingRequestReleasesTheBlock(
        RefundStatus existingStatus
    ) {
        var owner = TokenTestFixture.create(jdbc);
        long paymentId = ProductionPaymentFixture.create(jdbc, owner.botId, 15000);
        long existingRefundId = saveExistingRefund(owner, paymentId, existingStatus);

        var view = assertListAndDetailMatch(owner, paymentId);

        assertThat(view.refundEligible()).isTrue();
        assertThat(view.refundIneligibleReason()).isNull();

        var customer = new LoginUser(owner.memberId, Role.CLIENT);
        var reapplied = refundApplyService.apply(customer, paymentId, "환불 재신청");

        assertThat(reapplied.status()).isEqualTo(RefundStatus.REQUESTED);
        assertThat(reapplied.id()).isNotEqualTo(Long.toString(existingRefundId));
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

    @Test
    void 환불_신청이_없으면_환불_요청_ID는_없다() {
        var owner = TokenTestFixture.create(jdbc);
        long paymentId = ProductionPaymentFixture.create(jdbc, owner.botId, 15000);

        assertThat(assertListAndDetailMatch(owner, paymentId).refundRequestId()).isNull();
    }

    @ParameterizedTest
    @EnumSource(value = RefundStatus.class, names = {"REQUESTED", "PROCESSING", "FAILED", "COMPLETED", "REJECTED"})
    void 진행_중이거나_끝나거나_반려된_환불은_요청_ID를_내려준다(RefundStatus status) {
        var owner = TokenTestFixture.create(jdbc);
        long paymentId = ProductionPaymentFixture.create(jdbc, owner.botId, 15000);
        long refundId = saveExistingRefundWithItem(owner, paymentId, status);

        assertThat(assertListAndDetailMatch(owner, paymentId).refundRequestId())
            .isEqualTo(Long.toString(refundId));
    }

    @ParameterizedTest
    @EnumSource(value = RefundStatus.class, names = {"CANCELED", "WITHDRAWN"})
    void 취소_철회된_환불은_요청_ID를_내려주지_않는다(RefundStatus status) {
        var owner = TokenTestFixture.create(jdbc);
        long paymentId = ProductionPaymentFixture.create(jdbc, owner.botId, 15000);
        saveExistingRefundWithItem(owner, paymentId, status);

        assertThat(assertListAndDetailMatch(owner, paymentId).refundRequestId()).isNull();
    }

    @Test
    void 취소_후_다시_신청하면_새_요청_ID를_내려준다() {
        var owner = TokenTestFixture.create(jdbc);
        long paymentId = ProductionPaymentFixture.create(jdbc, owner.botId, 15000);
        saveExistingRefundWithItem(owner, paymentId, RefundStatus.CANCELED);
        long newRefundId = saveExistingRefundWithItem(owner, paymentId, RefundStatus.REQUESTED);

        assertThat(assertListAndDetailMatch(owner, paymentId).refundRequestId())
            .isEqualTo(Long.toString(newRefundId));
    }

    @Test
    void 반려_후_다시_신청하면_새_요청_ID를_내려준다() {
        var owner = TokenTestFixture.create(jdbc);
        long paymentId = ProductionPaymentFixture.create(jdbc, owner.botId, 15000);
        saveExistingRefundWithItem(owner, paymentId, RefundStatus.REJECTED);
        long newRefundId = saveExistingRefundWithItem(owner, paymentId, RefundStatus.REQUESTED);

        assertThat(assertListAndDetailMatch(owner, paymentId).refundRequestId())
            .isEqualTo(Long.toString(newRefundId));
    }

    @Test
    void 반려된_적이_있는_충전_결제도_제작비_환불로_막히면_그_환불로_연결한다() {
        var owner = TokenTestFixture.create(jdbc);
        long productionId = ProductionPaymentFixture.create(jdbc, owner.botId, 15000);
        long tokenId = grantedTokenPayment(owner);
        long rejectedId = saveGeneralRefundWithItem(owner, productionId, tokenId, RefundStatus.REJECTED);
        assertThat(tokenView(owner, tokenId).refundRequestId()).isEqualTo(Long.toString(rejectedId));

        long initialId = saveExistingRefundWithItem(owner, productionId, RefundStatus.REQUESTED);

        var view = tokenView(owner, tokenId);
        assertThat(view.refundIneligibleReason()).isEqualTo("REFUND_REQUEST_BLOCKS_APPLICATION");
        assertThat(view.refundRequestId()).isEqualTo(Long.toString(initialId));
    }

    @Test
    void 제작비_환불이_반려되면_충전_결제는_다시_이전_신청으로_연결한다() {
        var owner = TokenTestFixture.create(jdbc);
        long productionId = ProductionPaymentFixture.create(jdbc, owner.botId, 15000);
        long tokenId = grantedTokenPayment(owner);
        long rejectedId = saveGeneralRefundWithItem(owner, productionId, tokenId, RefundStatus.REJECTED);
        saveExistingRefundWithItem(owner, productionId, RefundStatus.REJECTED);

        var view = tokenView(owner, tokenId);
        assertThat(view.refundEligible()).isTrue();
        assertThat(view.refundRequestId()).isEqualTo(Long.toString(rejectedId));
    }

    @Test
    void 일반_환불이_진행_중인_충전_결제는_제작비_환불이_있어도_자기_환불로_연결한다() {
        var owner = TokenTestFixture.create(jdbc);
        long productionId = ProductionPaymentFixture.create(jdbc, owner.botId, 15000);
        long tokenId = grantedTokenPayment(owner);
        long generalId = saveGeneralRefundWithItem(owner, productionId, tokenId, RefundStatus.REQUESTED);
        jdbc.update("UPDATE token_lots SET refund_locked = 1 WHERE payment_id = ?", tokenId);
        entityManager.clear();
        saveExistingRefundWithItem(owner, productionId, RefundStatus.REQUESTED);

        assertThat(tokenView(owner, tokenId).refundRequestId()).isEqualTo(Long.toString(generalId));
    }

    private long grantedTokenPayment(TokenTestFixture owner) {
        long paymentId = owner.createPayment("query-token-link-" + UUID.randomUUID());
        chatbotService.lockBot(owner.botId);
        grantService.grantPurchased(owner.botId, paymentId, 50);
        return paymentId;
    }

    // 결제가 2건이라 목록에서 해당 결제를 찾아 상세와 같은지 확인
    private PaymentView tokenView(TokenTestFixture owner, long paymentId) {
        var customer = new LoginUser(owner.memberId, Role.CLIENT);
        var detail = service.getPayment(customer, paymentId);
        assertThat(service.listPayments(customer, null, 30).items()).contains(detail);
        return detail;
    }

    private long saveGeneralRefundWithItem(
        TokenTestFixture owner, long productionId, long tokenId, RefundStatus status
    ) {
        long refundId = saveExistingRefund(owner, productionId, status);
        jdbc.update("update refund_requests set kind = 'GENERAL_TOKEN' where id = ?", refundId);
        refundItems.saveAndFlush(RefundItem.create(
            refundId, tokenId, 5000, "query-test:" + UUID.randomUUID(), Instant.now()));
        return refundId;
    }

    private long saveExistingRefundWithItem(TokenTestFixture owner, long paymentId, RefundStatus status) {
        long refundId = saveExistingRefund(owner, paymentId, status);
        refundItems.saveAndFlush(RefundItem.create(
            refundId, paymentId, 15000, "query-test:" + UUID.randomUUID(), Instant.now()));
        return refundId;
    }

    private long saveExistingRefund(
        TokenTestFixture owner, long paymentId, RefundStatus status
    ) {
        Long jobId = jdbc.queryForObject(
            "select id from production_jobs where paid_payment_id = ?", Long.class, paymentId);

        var request = refundRequests.saveAndFlush(RefundRequest.requestByCustomer(
            owner.botId, jobId, owner.memberId, RefundKind.INITIAL,
            "기존 환불 신청", "query-test:" + UUID.randomUUID(), Instant.now()
        ));

        // 기존 요청 상태만 바꿔 조회와 신청의 차단 기준을 같은 조건에서 검증한다.
        jdbc.update("update refund_requests set status = ? where id = ?",
            status.name(), request.getId());

        return request.getId();
    }

    private PaymentView assertListAndDetailMatch(TokenTestFixture owner, long paymentId) {
        var customer = new LoginUser(owner.memberId, Role.CLIENT);
        var detail = service.getPayment(customer, paymentId);
        var list = service.listPayments(customer, null, 30);

        assertThat(list.items()).containsExactly(detail);
        return detail;
    }
}
