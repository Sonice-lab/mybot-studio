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
import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.global.external.payment.PgRefund;
import com.ragdesk.platform.global.external.payment.PgStatus;
import com.ragdesk.platform.payment.refund.service.RefundReconcileFacade.Result;
import com.ragdesk.platform.token.TokenTestFixture;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.function.Supplier;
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

// #69 환불 대조 (API-07-07). 게이트웨이만 Mock
// Facade는 트랜잭션 밖에서만 돌아서(NEVER) 테스트에 @Transactional을 붙이지 않고 끝나면 직접 지움
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class RefundReconcileTest {

    @Autowired private RefundExecutionFacade executionFacade;
    @Autowired private RefundReconcileFacade reconcileFacade;
    @Autowired private RefundAutoRegistrationService registration;
    @Autowired private ChatbotService chatbotService;
    @Autowired private TransactionTemplate tx;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private RefundReconcileRunner runner;

    @MockitoBean private PaymentGateway gateway;

    private TokenTestFixture customer;
    private long paymentId;
    private long refundId;
    private String pgPaymentId;

    @BeforeEach
    void setUp() {
        customer = TokenTestFixture.create(jdbc);
        // 지연 결제 5,000원 환불: PG 응답이 애매해서 UNKNOWN으로 남은 상태까지 만듦
        pgPaymentId = "pay-late-" + UUID.randomUUID();
        paymentId = customer.createPayment(pgPaymentId);
        refundId = register(() -> registration.registerLatePayment(customer.botId, null, paymentId));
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
        jdbc.update("UPDATE production_jobs SET paid_payment_id = NULL WHERE bot_id = ?", customer.botId);
        customer.delete();
    }

    @Test
    void PG에서는_환불됐지만_응답을_못_받은_항목은_대조로_성공_처리되고_PG는_다시_부르지_않는다() {
        executeWithUnclearResponse();
        given(gateway.getCancelledAmount(anyString())).willReturn(OptionalLong.of(5000));

        assertThat(reconcileFacade.reconcile(itemId())).isEqualTo(Result.RESOLVED);

        assertThat(status()).isEqualTo("COMPLETED");
        assertThat(text("SELECT CONCAT(status, ':', refunded_amount) FROM payments WHERE id = ?", paymentId))
            .isEqualTo("REFUNDED:5000");
        assertThat(attempts()).isEqualTo("1:SUCCEEDED");
        verify(gateway, times(1)).refund(anyString(), anyLong(), anyString()); // 돈은 한 번만
    }

    @Test
    void PG에_취소_기록이_없으면_마지막_시도_후_10분이_지난_뒤에만_실패로_확정한다() {
        executeWithUnclearResponse();
        given(gateway.getCancelledAmount(anyString())).willReturn(OptionalLong.of(0));

        assertThat(reconcileFacade.reconcile(itemId())).isEqualTo(Result.UNCONFIRMED);
        assertThat(status()).isEqualTo("UNKNOWN");

        jdbc.update("""
            UPDATE refund_attempts a JOIN refund_items i ON a.item_id = i.id
            SET a.created_at = TIMESTAMPADD(MINUTE, -11, a.created_at)
            WHERE i.refund_id = ?
            """, refundId);
        assertThat(reconcileFacade.reconcile(itemId())).isEqualTo(Result.RESOLVED);

        assertThat(status()).isEqualTo("FAILED");
        assertThat(text("SELECT status FROM payments WHERE id = ?", paymentId)).isEqualTo("PAID");
        assertThat(attempts()).isEqualTo("1:FAILED");
    }

    @Test
    void PG_조회_결과가_애매하면_그대로_둔다() {
        executeWithUnclearResponse();
        given(gateway.getCancelledAmount(anyString())).willReturn(OptionalLong.empty());

        assertThat(reconcileFacade.reconcile(itemId())).isEqualTo(Result.UNCONFIRMED);

        assertThat(status()).isEqualTo("UNKNOWN");
        assertThat(attempts()).isEqualTo("1:UNKNOWN");
    }

    @Test
    void 이미_성공한_항목은_대조_대상이_아니고_PG도_조회하지_않는다() {
        given(gateway.refund(anyString(), anyLong(), anyString()))
            .willReturn(new PgRefund("pg", PgStatus.SUCCEEDED, 5000));
        executionFacade.execute(refundId);

        assertThat(reconcileFacade.reconcile(itemId())).isEqualTo(Result.NOT_TARGET);
        verify(gateway, never()).getCancelledAmount(anyString());
    }

    @Test
    void 항목은_모두_확정됐는데_요청_결과_계산이_빠진_건은_10분_뒤_자동_대조가_정리한다() {
        executeWithUnclearResponse();
        // 대조로 항목은 확정했는데 요청 결과 계산(TX C)이 실패한 상태를 만듦
        jdbc.update("UPDATE refund_items SET status = 'FAILED' WHERE refund_id = ?", refundId);
        jdbc.update("""
            UPDATE refund_attempts a JOIN refund_items i ON a.item_id = i.id
            SET a.status = 'FAILED', a.completed_at = CURRENT_TIMESTAMP(6)
            WHERE i.refund_id = ?
            """, refundId);

        runner.runOnce();
        assertThat(status()).isEqualTo("UNKNOWN"); // 아직 10분 안 됨 (막 시작한 재시도와 겹치지 않게)

        jdbc.update("UPDATE refund_requests SET updated_at = TIMESTAMPADD(MINUTE, -11, updated_at) WHERE id = ?",
            refundId);
        runner.runOnce();

        assertThat(status()).isEqualTo("FAILED");
        verify(gateway, never()).getCancelledAmount(pgPaymentId); // 확정된 항목은 PG를 조회하지 않음
    }

    @Test
    void 이미_결과가_정해진_요청에_결과_계산을_다시_불러도_바뀌지_않는다() {
        given(gateway.refund(anyString(), anyLong(), anyString()))
            .willReturn(new PgRefund("pg", PgStatus.SUCCEEDED, 5000));
        executionFacade.execute(refundId);
        jdbc.update("UPDATE refund_requests SET updated_at = TIMESTAMPADD(MINUTE, -11, updated_at) WHERE id = ?",
            refundId);

        runner.runOnce();

        assertThat(status()).isEqualTo("COMPLETED");
        assertThat(text("SELECT CONCAT(status, ':', refunded_amount) FROM payments WHERE id = ?", paymentId))
            .isEqualTo("REFUNDED:5000"); // 환불액이 두 번 더해지지 않음
    }

    private void executeWithUnclearResponse() {
        given(gateway.refund(anyString(), anyLong(), anyString())).willReturn(new PgRefund("pg", PgStatus.PENDING, 0));
        executionFacade.execute(refundId);
        assertThat(status()).isEqualTo("UNKNOWN");
    }

    private long register(Supplier<Long> call) {
        return tx.execute(status -> {
            chatbotService.lockBot(customer.botId);
            return call.get();
        });
    }

    private long itemId() {
        return jdbc.queryForObject("SELECT id FROM refund_items WHERE refund_id = ?", Long.class, refundId);
    }

    private String status() {
        return text("SELECT status FROM refund_requests WHERE id = ?", refundId);
    }

    private String attempts() {
        return jdbc.queryForObject("""
            SELECT GROUP_CONCAT(CONCAT(a.attempt, ':', a.status) ORDER BY a.attempt)
            FROM refund_attempts a JOIN refund_items i ON a.item_id = i.id WHERE i.refund_id = ?
            """, String.class, refundId);
    }

    private String text(String sql, Object arg) {
        return jdbc.queryForObject(sql, String.class, arg);
    }
}
