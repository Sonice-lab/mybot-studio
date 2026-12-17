package com.ragdesk.platform.payment.refund.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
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

// 승인된 환불의 PG 실행 (#31 4차). PG 결과를 정하려고 게이트웨이를 Mock으로 바꿈
// Facade는 트랜잭션 밖에서만 돌아서(NEVER) 테스트에 @Transactional을 붙이지 않고 끝나면 직접 지움
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class RefundExecutionFacadeTest {

    @Autowired
    private RefundExecutionFacade facade;

    @Autowired
    private RefundApplyService applyService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private PaymentGateway gateway;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private TokenGrantService grantService;

    private TokenTestFixture customer;
    private long paymentId;
    private long refundId;

    @BeforeEach
    void setUp() {
        customer = TokenTestFixture.create(jdbc);
        paymentId = ProductionPaymentFixture.create(jdbc, customer.botId, 15000);
        refundId = Long.parseLong(applyService.apply(
            new LoginUser(customer.memberId, Role.CLIENT), paymentId, "실행 테스트").id());
        // 승인은 기존 API 테스트가 확인하므로 여기서는 상태만 맞춤
        jdbc.update("UPDATE refund_requests SET status = 'APPROVED', approved_at = CURRENT_TIMESTAMP(6) WHERE id = ?",
            refundId);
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
    void PG_성공이면_결제_환불액_반영과_챗봇_종료를_한번에_한다() {
        given(gateway.refund(anyString(), anyLong(), anyString()))
            .willReturn(new PgRefund("pg", PgStatus.SUCCEEDED, 15000));

        facade.execute(refundId);

        assertThat(text("SELECT status FROM refund_requests WHERE id = ?", refundId)).isEqualTo("COMPLETED");
        assertThat(text("SELECT IF(pg_started_at IS NULL, 'N', 'Y') FROM refund_requests WHERE id = ?", refundId))
            .isEqualTo("Y");
        assertThat(text("SELECT status FROM refund_items WHERE refund_id = ?", refundId)).isEqualTo("SUCCEEDED");
        assertThat(attemptRow()).isEqualTo("SUCCEEDED:-");
        assertThat(text("SELECT CONCAT(status, ':', refunded_amount) FROM payments WHERE id = ?", paymentId))
            .isEqualTo("REFUNDED:15000");
        assertThat(text("SELECT status FROM production_jobs WHERE bot_id = ?", customer.botId)).isEqualTo("COMPLETED");
        assertThat(text("SELECT lifecycle FROM bots WHERE id = ?", customer.botId)).isEqualTo("REVOKED");
        assertThat(notificationCount("REFUND_COMPLETED:refund:" + refundId)).isEqualTo(1);
    }

    @Test
    void PG_성공이면_남은_기본_토큰을_회수하고_원장에_기록한다() {
        // 최초 승인 때처럼 챗봇을 잠그고 기본 100개 지급
        tx.executeWithoutResult(status -> {
            chatbotService.lockBot(customer.botId);
            grantService.grantBasic(customer.botId);
        });
        given(gateway.refund(anyString(), anyLong(), anyString()))
            .willReturn(new PgRefund("pg", PgStatus.SUCCEEDED, 15000));

        facade.execute(refundId);

        assertThat(text("SELECT available FROM token_wallets WHERE bot_id = ?", customer.botId)).isEqualTo("0");
        assertThat(text("""
            SELECT CONCAT(l.kind, ':', l.delta_available) FROM token_ledger l
            JOIN token_wallets w ON l.wallet_id = w.id
            WHERE w.bot_id = ? AND l.kind = 'RECOVER'
            """, customer.botId)).isEqualTo("RECOVER:-100");
    }

    @Test
    void 같은_요청을_다시_실행해도_PG는_한_번만_부른다() {
        given(gateway.refund(anyString(), anyLong(), anyString()))
            .willReturn(new PgRefund("pg", PgStatus.SUCCEEDED, 15000));

        facade.execute(refundId);
        facade.execute(refundId);

        verify(gateway, times(1)).refund(anyString(), anyLong(), anyString());
        assertThat(text("SELECT COUNT(*) FROM refund_attempts a JOIN refund_items i ON a.item_id = i.id "
            + "WHERE i.refund_id = ?", refundId)).isEqualTo("1");
    }

    @Test
    void PG_실패면_실패로_기록하고_차단을_유지한다() {
        given(gateway.refund(anyString(), anyLong(), anyString()))
            .willReturn(new PgRefund("pg", PgStatus.FAILED, 0));

        facade.execute(refundId);

        assertThat(text("SELECT status FROM refund_requests WHERE id = ?", refundId)).isEqualTo("FAILED");
        assertThat(text("SELECT status FROM refund_items WHERE refund_id = ?", refundId)).isEqualTo("FAILED");
        assertThat(attemptRow()).isEqualTo("FAILED:PG_FAILED");
        assertThat(text("SELECT CONCAT(status, ':', refunded_amount) FROM payments WHERE id = ?", paymentId))
            .isEqualTo("PAID:0");
        assertThat(text("SELECT status FROM production_jobs WHERE bot_id = ?", customer.botId)).isEqualTo("COMPLETED");
        assertThat(text("SELECT CONCAT(lifecycle, ':', refund_block) FROM bots WHERE id = ?", customer.botId))
            .isEqualTo("ISSUED:1");
        assertThat(notificationCount("REFUND_FAILED:refund:" + refundId)).isEqualTo(1);
    }

    @Test
    void PG_호출이_예외로_끝나면_불명으로_두고_결제는_바꾸지_않는다() {
        given(gateway.refund(anyString(), anyLong(), anyString()))
            .willThrow(new IllegalStateException("timeout"));

        facade.execute(refundId);

        assertThat(text("SELECT status FROM refund_requests WHERE id = ?", refundId)).isEqualTo("UNKNOWN");
        assertThat(attemptRow()).isEqualTo("UNKNOWN:PG_ERROR");
        assertThat(text("SELECT CONCAT(status, ':', refunded_amount) FROM payments WHERE id = ?", paymentId))
            .isEqualTo("PAID:0");
        assertThat(text("SELECT CONCAT(lifecycle, ':', refund_block) FROM bots WHERE id = ?", customer.botId))
            .isEqualTo("ISSUED:1");
    }

    private String attemptRow() {
        return text("""
            SELECT CONCAT(a.status, ':', COALESCE(a.error_code, '-'))
            FROM refund_attempts a JOIN refund_items i ON a.item_id = i.id
            WHERE i.refund_id = ?
            """, refundId);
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
