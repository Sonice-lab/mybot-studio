package com.ragdesk.platform.payment.refund.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.global.external.payment.PgRefund;
import com.ragdesk.platform.global.external.payment.PgStatus;
import com.ragdesk.platform.payment.ProductionPaymentFixture;
import com.ragdesk.platform.token.TokenTestFixture;
import com.ragdesk.platform.token.service.TokenGrantService;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

// 최초 환불 정산 (#69, BR-REF-02): 제작비 전액 + 충전 결제 미환불액 전액(사용한 토큰 포함)을 결제마다 환불
// Facade는 트랜잭션 밖에서만 돌아서(NEVER) @Transactional 없이 실제로 커밋하고 끝나면 직접 지움
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class InitialSettlementExecutionTest {

    @Autowired private RefundExecutionFacade facade;
    @Autowired private RefundApplyService applyService;
    @Autowired private ChatbotService chatbotService;
    @Autowired private TokenGrantService grantService;
    @Autowired private TransactionTemplate tx;
    @Autowired private JdbcTemplate jdbc;

    @MockitoBean
    private PaymentGateway gateway;

    private TokenTestFixture customer;
    private long productionPaymentId;
    private long tokenPaymentId;
    private long refundId;

    @BeforeEach
    void setUp() {
        customer = TokenTestFixture.create(jdbc);
        productionPaymentId = ProductionPaymentFixture.create(jdbc, customer.botId, 15000);
        tokenPaymentId = customer.createPayment("pay-settle-" + UUID.randomUUID()); // 5,000원·50개
        tx.executeWithoutResult(status -> {
            chatbotService.lockBot(customer.botId);
            grantService.grantBasic(customer.botId);
            grantService.grantPurchased(customer.botId, tokenPaymentId, 50);
        });
        refundId = Long.parseLong(applyService.apply(
            new LoginUser(customer.memberId, Role.CLIENT), productionPaymentId, "정산 테스트").id());
        jdbc.update("UPDATE refund_requests SET status = 'APPROVED', approved_at = CURRENT_TIMESTAMP(6) WHERE id = ?",
            refundId);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("""
            DELETE a FROM refund_attempts a
            JOIN refund_items i ON a.item_id = i.id
            JOIN refund_requests r ON i.refund_id = r.id
            WHERE r.bot_id = ?
            """, customer.botId);
        jdbc.update("DELETE i FROM refund_items i JOIN refund_requests r ON i.refund_id = r.id WHERE r.bot_id = ?",
            customer.botId);
        jdbc.update("DELETE FROM refund_requests WHERE bot_id = ?", customer.botId);
        jdbc.update("DELETE FROM notifications WHERE member_id = ?", customer.memberId);
        jdbc.update("UPDATE production_jobs SET paid_payment_id = NULL WHERE bot_id = ?", customer.botId);
        customer.delete();
    }

    @Test
    void 일부_사용한_충전_건도_사용분까지_전액_환불한다() {
        useTokens(15); // 50개 중 15개 사용해도 5,000원 전액, 남은 35개는 회수
        pgSucceedsAll();

        facade.execute(refundId);

        assertThat(text("SELECT status FROM refund_requests WHERE id = ?", refundId)).isEqualTo("COMPLETED");
        assertThat(text("SELECT COUNT(*) FROM refund_items WHERE refund_id = ?", refundId)).isEqualTo("2");
        assertThat(payment(productionPaymentId)).isEqualTo("REFUNDED:15000");
        assertThat(payment(tokenPaymentId)).isEqualTo("REFUNDED:5000");
        assertThat(text("SELECT CONCAT(available, ':', recovered) FROM token_lots WHERE payment_id = ?",
            tokenPaymentId)).isEqualTo("0:35");
        assertThat(text("SELECT available FROM token_wallets WHERE bot_id = ?", customer.botId)).isEqualTo("0");
        assertThat(text("SELECT lifecycle FROM bots WHERE id = ?", customer.botId)).isEqualTo("REVOKED");
        verify(gateway, times(2)).refund(anyString(), anyLong(), anyString());
    }

    @Test
    void 쓰지_않은_충전_건은_전액_환불한다() {
        pgSucceedsAll();

        facade.execute(refundId);

        assertThat(payment(tokenPaymentId)).isEqualTo("REFUNDED:5000");
    }

    @Test
    void 모두_사용한_충전_건도_전액_환불한다() {
        useTokens(50); // 남은 토큰 0개
        pgSucceedsAll();

        facade.execute(refundId);

        assertThat(text("SELECT status FROM refund_requests WHERE id = ?", refundId)).isEqualTo("COMPLETED");
        assertThat(text("SELECT COUNT(*) FROM refund_items WHERE refund_id = ?", refundId)).isEqualTo("2");
        assertThat(payment(tokenPaymentId)).isEqualTo("REFUNDED:5000");
        assertThat(text("SELECT CONCAT(available, ':', recovered) FROM token_lots WHERE payment_id = ?",
            tokenPaymentId)).isEqualTo("0:0");
        verify(gateway, times(2)).refund(anyString(), anyLong(), anyString());
    }

    @Test
    void 일반_환불이_끝난_충전_건은_정산에서_뺀다() {
        // 일반 토큰 환불 완료 상태: 결제 전액 환불, 묶음 회수 (잠금이 남아 있어도 정산을 막지 않아야 함)
        jdbc.update("UPDATE payments SET status = 'REFUNDED', refunded_amount = amount WHERE id = ?", tokenPaymentId);
        jdbc.update("UPDATE token_lots SET recovered = available, available = 0, refund_locked = 1 WHERE payment_id = ?",
            tokenPaymentId);
        jdbc.update("UPDATE token_wallets SET available = available - 50 WHERE bot_id = ?", customer.botId);
        pgSucceedsAll();

        facade.execute(refundId);

        assertThat(text("SELECT status FROM refund_requests WHERE id = ?", refundId)).isEqualTo("COMPLETED");
        assertThat(text("SELECT COUNT(*) FROM refund_items WHERE refund_id = ?", refundId)).isEqualTo("1");
        assertThat(payment(productionPaymentId)).isEqualTo("REFUNDED:15000");
        verify(gateway, times(1)).refund(anyString(), anyLong(), anyString());
    }

    @Test
    void 충전_항목만_실패하면_일부_완료로_두고_챗봇_종료와_차단_해제를_하지_않는다() {
        useTokens(15);
        given(gateway.refund(anyString(), anyLong(), anyString())).willAnswer(invocation -> {
            long amount = invocation.getArgument(1);
            PgStatus status = amount == 5000 ? PgStatus.FAILED : PgStatus.SUCCEEDED;
            return new PgRefund("pg-" + amount, status, status == PgStatus.SUCCEEDED ? amount : 0);
        });

        facade.execute(refundId);

        assertThat(text("SELECT status FROM refund_requests WHERE id = ?", refundId)).isEqualTo("PARTIAL");
        assertThat(payment(productionPaymentId)).isEqualTo("REFUNDED:15000");
        assertThat(payment(tokenPaymentId)).isEqualTo("PAID:0");
        assertThat(text("SELECT CONCAT(refund_locked, ':', available) FROM token_lots WHERE payment_id = ?",
            tokenPaymentId)).isEqualTo("1:35");
        assertThat(text("SELECT CONCAT(lifecycle, ':', refund_block) FROM bots WHERE id = ?", customer.botId))
            .isEqualTo("ISSUED:1");
    }

    @Test
    void 질문_처리_중인_토큰이_있으면_정산하지_않고_다음에_다시_시도한다() {
        jdbc.update("UPDATE token_lots SET available = available - 1, reserved = 1 WHERE payment_id = ?",
            tokenPaymentId);
        pgSucceedsAll();

        facade.execute(refundId);

        assertThat(text("SELECT CONCAT(status, ':', IF(pg_started_at IS NULL, 'N', 'Y')) FROM refund_requests "
            + "WHERE id = ?", refundId)).isEqualTo("APPROVED:N");
        assertThat(text("SELECT COUNT(*) FROM refund_items WHERE refund_id = ?", refundId)).isEqualTo("1");
        verify(gateway, never()).refund(anyString(), anyLong(), anyString());
    }

    // 묶음과 지갑을 같이 줄여 "사용한" 상태로 맞춤
    private void useTokens(int used) {
        jdbc.update("UPDATE token_lots SET available = available - ?, used = used + ? WHERE payment_id = ?",
            used, used, tokenPaymentId);
        jdbc.update("UPDATE token_wallets SET available = available - ? WHERE bot_id = ?", used, customer.botId);
    }

    private void pgSucceedsAll() {
        given(gateway.refund(anyString(), anyLong(), anyString())).willAnswer(invocation -> {
            long amount = invocation.getArgument(1);
            return new PgRefund("pg-" + amount, PgStatus.SUCCEEDED, amount);
        });
    }

    private String payment(long paymentId) {
        return text("SELECT CONCAT(status, ':', refunded_amount) FROM payments WHERE id = ?", paymentId);
    }

    private String text(String sql, Object... args) {
        return jdbc.queryForObject(sql, String.class, args);
    }
}
