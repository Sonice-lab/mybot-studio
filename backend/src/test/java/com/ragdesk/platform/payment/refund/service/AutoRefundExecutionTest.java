package com.ragdesk.platform.payment.refund.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.global.external.payment.PgRefund;
import com.ragdesk.platform.global.external.payment.PgStatus;
import com.ragdesk.platform.payment.ProductionPaymentFixture;
import com.ragdesk.platform.token.TokenTestFixture;
import com.ragdesk.platform.token.service.TokenGrantService;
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

// #69 자동 등록 환불(제작 불가·지연 결제)의 PG 실행. 게이트웨이만 Mock
// Facade는 트랜잭션 밖에서만 돌아서(NEVER) 테스트에 @Transactional을 붙이지 않고 끝나면 직접 지움
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class AutoRefundExecutionTest {

    @Autowired private RefundExecutionFacade facade;
    @Autowired private RefundAutoRegistrationService registration;
    @Autowired private ChatbotService chatbotService;
    @Autowired private TokenGrantService grantService;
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

    // FK 순서: 시도 → 항목 → 요청 → 알림 → 작업의 결제 연결 해제 → 나머지는 fixture가 정리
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
    void 제작_불가_최초_환불이_성공하면_작업은_REFUNDED_승인_전_챗봇은_REVOKED이고_주인에게_알린다() {
        long paymentId = impossibleSetUp();
        long refundId = register(() -> registration.registerImpossible(customer.botId, jobId, 1, paymentId, "자료 손상"));
        approve(refundId);
        pgSucceeds(15000);

        facade.execute(refundId);

        assertThat(text("SELECT status FROM refund_requests WHERE id = ?", refundId)).isEqualTo("COMPLETED");
        assertThat(text("SELECT CONCAT(status, ':', refunded_amount) FROM payments WHERE id = ?", paymentId))
            .isEqualTo("REFUNDED:15000");
        assertThat(text("SELECT status FROM production_jobs WHERE id = ?", jobId)).isEqualTo("REFUNDED");
        assertThat(text("SELECT lifecycle FROM bots WHERE id = ?", customer.botId)).isEqualTo("REVOKED");
        assertThat(notificationCount("REFUND_COMPLETED:refund:" + refundId)).isEqualTo(1); // 신청자 없음 → 주인
    }

    @Test
    void 제작_불가_환불을_이번에_실행하지_못하면_작업_상태_변경도_되돌린다() {
        long paymentId = impossibleSetUp();
        // 질문 처리 중인 충전 토큰 → 정산 불가 → 이번엔 건너뜀
        long tokenPaymentId = customer.createPayment("pay-auto-" + UUID.randomUUID());
        tx.executeWithoutResult(status -> {
            chatbotService.lockBot(customer.botId);
            grantService.grantPurchased(customer.botId, tokenPaymentId, 50);
        });
        jdbc.update("UPDATE token_lots SET available = available - 1, reserved = 1 WHERE payment_id = ?",
            tokenPaymentId);
        long refundId = register(() -> registration.registerImpossible(customer.botId, jobId, 1, paymentId, "자료 손상"));
        approve(refundId);

        facade.execute(refundId);

        verify(gateway, never()).refund(anyString(), anyLong(), anyString());
        assertThat(text("SELECT CONCAT(status, ':', IF(pg_started_at IS NULL, 'N', 'Y')) FROM refund_requests "
            + "WHERE id = ?", refundId)).isEqualTo("APPROVED:N");
        assertThat(text("SELECT status FROM production_jobs WHERE id = ?", jobId)).isEqualTo("IMPOSSIBLE");
    }

    @Test
    void 지연_결제_환불이_성공하면_그_결제만_환불하고_챗봇과_작업은_그대로다() {
        long latePaymentId = customer.createPayment("pay-late-" + UUID.randomUUID()); // 5,000원
        long refundId = register(() -> registration.registerLatePayment(customer.botId, null, latePaymentId));
        approve(refundId);
        pgSucceeds(5000);

        facade.execute(refundId);

        assertThat(text("SELECT status FROM refund_requests WHERE id = ?", refundId)).isEqualTo("COMPLETED");
        assertThat(text("SELECT CONCAT(status, ':', refunded_amount) FROM payments WHERE id = ?", latePaymentId))
            .isEqualTo("REFUNDED:5000");
        assertThat(text("SELECT lifecycle FROM bots WHERE id = ?", customer.botId)).isEqualTo("ISSUED");
        assertThat(text("SELECT status FROM production_jobs WHERE id = ?", jobId)).isEqualTo("COMPLETED");
        assertThat(notificationCount("REFUND_COMPLETED:refund:" + refundId)).isEqualTo(1);
    }

    // 제작 불가 판정은 승인 전 챗봇의 완료 전 작업에서 일어남
    private long impossibleSetUp() {
        long paymentId = ProductionPaymentFixture.create(jdbc, customer.botId, 15000);
        jdbc.update("UPDATE production_jobs SET status = 'IMPOSSIBLE' WHERE id = ?", jobId);
        jdbc.update("UPDATE bots SET lifecycle = 'PROVISIONING' WHERE id = ?", customer.botId);
        return paymentId;
    }

    // 자동 등록 계약은 호출자 트랜잭션에서 챗봇을 먼저 잠근 뒤 부름 (MANDATORY)
    private long register(Supplier<Long> call) {
        return tx.execute(status -> {
            chatbotService.lockBot(customer.botId);
            return call.get();
        });
    }

    // 승인은 기존 API 테스트가 확인하므로 여기서는 상태만 맞춤
    private void approve(long refundId) {
        jdbc.update("UPDATE refund_requests SET status = 'APPROVED', approved_at = CURRENT_TIMESTAMP(6) WHERE id = ?",
            refundId);
    }

    private void pgSucceeds(long amount) {
        given(gateway.refund(anyString(), anyLong(), anyString()))
            .willReturn(new PgRefund("pg", PgStatus.SUCCEEDED, amount));
    }

    private long notificationCount(String eventKey) {
        Long count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM notifications WHERE member_id = ? AND event_key = ?",
            Long.class, customer.memberId, eventKey);
        return count == null ? 0 : count;
    }

    private String text(String sql, Object arg) {
        return jdbc.queryForObject(sql, String.class, arg);
    }
}
