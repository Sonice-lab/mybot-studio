package com.ragdesk.platform.payment.refund.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.global.external.payment.PgRefund;
import com.ragdesk.platform.global.external.payment.PgStatus;
import com.ragdesk.platform.payment.ProductionPaymentFixture;
import com.ragdesk.platform.token.TokenTestFixture;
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

// #69 확정 실패 항목 재시도 (API-07-08). 게이트웨이만 Mock
// Facade는 트랜잭션 밖에서만 돌아서(NEVER) 테스트에 @Transactional을 붙이지 않고 끝나면 직접 지움
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class RefundRetryTest {

    @Autowired private RefundExecutionFacade facade;
    @Autowired private RefundAutoRegistrationService registration;
    @Autowired private ChatbotService chatbotService;
    @Autowired private TransactionTemplate tx;
    @Autowired private JdbcTemplate jdbc;

    @MockitoBean private PaymentGateway gateway;

    private TokenTestFixture customer;
    private long jobId;

    @BeforeEach
    void setUp() {
        customer = TokenTestFixture.create(jdbc);
        jobId = jdbc.queryForObject("SELECT id FROM production_jobs WHERE bot_id = ?", Long.class, customer.botId);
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
    void 제작_불가_환불이_실패한_뒤_재시도로_성공하면_완료되고_작업과_챗봇도_정리된다() {
        long paymentId = ProductionPaymentFixture.create(jdbc, customer.botId, 15000);
        jdbc.update("UPDATE production_jobs SET status = 'IMPOSSIBLE' WHERE id = ?", jobId);
        jdbc.update("UPDATE bots SET lifecycle = 'PROVISIONING' WHERE id = ?", customer.botId);
        long refundId = register(() -> registration.registerImpossible(customer.botId, jobId, 1, paymentId, "자료 손상"));
        approve(refundId);
        given(gateway.refund(anyString(), anyLong(), anyString()))
            .willReturn(new PgRefund("pg", PgStatus.FAILED, 0), new PgRefund("pg", PgStatus.SUCCEEDED, 15000));

        facade.execute(refundId);
        assertThat(status(refundId)).isEqualTo("FAILED");
        assertThat(text("SELECT status FROM production_jobs WHERE id = ?", jobId)).isEqualTo("REFUNDING");

        facade.retry(itemOf(refundId));

        assertThat(status(refundId)).isEqualTo("COMPLETED");
        assertThat(text("SELECT CONCAT(status, ':', refunded_amount) FROM payments WHERE id = ?", paymentId))
            .isEqualTo("REFUNDED:15000");
        assertThat(text("SELECT status FROM production_jobs WHERE id = ?", jobId)).isEqualTo("REFUNDED");
        assertThat(text("SELECT lifecycle FROM bots WHERE id = ?", customer.botId)).isEqualTo("REVOKED");
        assertThat(attempts(refundId)).isEqualTo("1:FAILED,2:SUCCEEDED");
    }

    @Test
    void 재시도도_실패하면_실패로_남고_다시_재시도할_수_있다() {
        long latePaymentId = customer.createPayment("pay-late-" + UUID.randomUUID()); // 5,000원
        long refundId = register(() -> registration.registerLatePayment(customer.botId, null, latePaymentId));
        approve(refundId);
        given(gateway.refund(anyString(), anyLong(), anyString())).willReturn(new PgRefund("pg", PgStatus.FAILED, 0));

        facade.execute(refundId);
        facade.retry(itemOf(refundId));

        assertThat(status(refundId)).isEqualTo("FAILED");
        assertThat(attempts(refundId)).isEqualTo("1:FAILED,2:FAILED");
        assertThat(text("SELECT status FROM payments WHERE id = ?", latePaymentId)).isEqualTo("PAID");
    }

    @Test
    void 성공한_항목은_재시도할_수_없다() {
        long latePaymentId = customer.createPayment("pay-late-" + UUID.randomUUID());
        long refundId = register(() -> registration.registerLatePayment(customer.botId, null, latePaymentId));
        approve(refundId);
        given(gateway.refund(anyString(), anyLong(), anyString()))
            .willReturn(new PgRefund("pg", PgStatus.SUCCEEDED, 5000));
        facade.execute(refundId);

        assertThatThrownBy(() -> facade.retry(itemOf(refundId)))
            .isInstanceOf(BusinessException.class)
            .extracting(e -> ((BusinessException) e).errorCode())
            .isEqualTo(CommonErrorCode.INVALID_STATE);
        verify(gateway, times(1)).refund(anyString(), anyLong(), anyString()); // 돈은 한 번만
    }

    private long register(Supplier<Long> call) {
        return tx.execute(status -> {
            chatbotService.lockBot(customer.botId);
            return call.get();
        });
    }

    private void approve(long refundId) {
        jdbc.update("UPDATE refund_requests SET status = 'APPROVED', approved_at = CURRENT_TIMESTAMP(6) WHERE id = ?",
            refundId);
    }

    private long itemOf(long refundId) {
        return jdbc.queryForObject("SELECT id FROM refund_items WHERE refund_id = ?", Long.class, refundId);
    }

    private String status(long refundId) {
        return text("SELECT status FROM refund_requests WHERE id = ?", refundId);
    }

    private String attempts(long refundId) {
        return jdbc.queryForObject("""
            SELECT GROUP_CONCAT(CONCAT(a.attempt, ':', a.status) ORDER BY a.attempt)
            FROM refund_attempts a JOIN refund_items i ON a.item_id = i.id WHERE i.refund_id = ?
            """, String.class, refundId);
    }

    private String text(String sql, Object arg) {
        return jdbc.queryForObject(sql, String.class, arg);
    }
}
