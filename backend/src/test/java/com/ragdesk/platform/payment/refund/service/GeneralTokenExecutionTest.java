package com.ragdesk.platform.payment.refund.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.global.external.payment.PgRefund;
import com.ragdesk.platform.global.external.payment.PgStatus;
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

// 일반 토큰 환불 PG 실행 (#69). Facade는 트랜잭션 밖에서만 돌아서(NEVER) 테스트에 @Transactional을 붙이지 않고 끝나면 직접 지움
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class GeneralTokenExecutionTest {

    @Autowired private RefundExecutionFacade facade;
    @Autowired private RefundApplyService applyService;
    @Autowired private ChatbotService chatbotService;
    @Autowired private TokenGrantService grantService;
    @Autowired private TransactionTemplate tx;
    @Autowired private JdbcTemplate jdbc;

    @MockitoBean
    private PaymentGateway gateway;

    private TokenTestFixture customer;
    private LoginUser client;
    private long paymentId;
    private long refundId;

    @BeforeEach
    void setUp() {
        customer = TokenTestFixture.create(jdbc);
        client = new LoginUser(customer.memberId, Role.CLIENT);
        paymentId = customer.createPayment("pay-general-exec-" + UUID.randomUUID()); // 5,000원·50개
        tx.executeWithoutResult(status -> {
            chatbotService.lockBot(customer.botId);
            grantService.grantPurchased(customer.botId, paymentId, 50);
        });
        refundId = apply();
        // 승인은 GeneralTokenRefundTest가 확인하므로 여기서는 상태만 맞춤
        jdbc.update("UPDATE refund_requests SET status = 'APPROVED', approved_at = CURRENT_TIMESTAMP(6) WHERE id = ?",
            refundId);
    }

    // FK 순서: 시도 → 항목 → 요청 → 알림 → 나머지(원장·묶음·지갑·결제)는 fixture가 정리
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
        customer.delete();
    }

    @Test
    void PG_성공이면_결제_환불액_반영과_그_묶음_회수를_하고_챗봇은_그대로_둔다() {
        given(gateway.refund(anyString(), anyLong(), anyString()))
            .willReturn(new PgRefund("pg", PgStatus.SUCCEEDED, 5000));

        facade.execute(refundId);

        assertThat(text("SELECT status FROM refund_requests WHERE id = ?", refundId)).isEqualTo("COMPLETED");
        assertThat(text("SELECT CONCAT(status, ':', refunded_amount) FROM payments WHERE id = ?", paymentId))
            .isEqualTo("REFUNDED:5000");
        assertThat(text("SELECT CONCAT(available, ':', recovered) FROM token_lots WHERE payment_id = ?", paymentId))
            .isEqualTo("0:50");
        assertThat(text("SELECT available FROM token_wallets WHERE bot_id = ?", customer.botId)).isEqualTo("0");
        assertThat(text("""
            SELECT CONCAT(l.kind, ':', l.delta_available) FROM token_ledger l
            JOIN token_wallets w ON l.wallet_id = w.id
            WHERE w.bot_id = ? AND l.kind = 'RECOVER'
            """, customer.botId)).isEqualTo("RECOVER:-50");
        assertThat(text("SELECT lifecycle FROM bots WHERE id = ?", customer.botId)).isEqualTo("ISSUED");
        assertThat(text("SELECT COUNT(*) FROM notifications WHERE member_id = ? AND event_key = ?",
            customer.memberId, "REFUND_COMPLETED:refund:" + refundId)).isEqualTo("1");
    }

    @Test
    void 확정_실패면_요청을_끝내고_묶음_잠금을_풀어_새로_신청할_수_있다() {
        given(gateway.refund(anyString(), anyLong(), anyString()))
            .willReturn(new PgRefund("pg", PgStatus.FAILED, 0));

        facade.execute(refundId);

        assertThat(text("SELECT status FROM refund_requests WHERE id = ?", refundId)).isEqualTo("FAILED");
        assertThat(text("SELECT refund_locked FROM token_lots WHERE payment_id = ?", paymentId)).isEqualTo("0");
        assertThat(text("SELECT refunded_amount FROM payments WHERE id = ?", paymentId)).isEqualTo("0");

        long reapplied = apply();
        assertThat(reapplied).isNotEqualTo(refundId);
    }

    @Test
    void PG_결과를_모르면_UNKNOWN으로_두고_묶음_잠금을_유지한다() {
        given(gateway.refund(anyString(), anyLong(), anyString())).willThrow(new RuntimeException("timeout"));

        facade.execute(refundId);

        assertThat(text("SELECT status FROM refund_requests WHERE id = ?", refundId)).isEqualTo("UNKNOWN");
        assertThat(text("SELECT refund_locked FROM token_lots WHERE payment_id = ?", paymentId)).isEqualTo("1");
        assertThat(text("SELECT available FROM token_wallets WHERE bot_id = ?", customer.botId)).isEqualTo("50");
    }

    private long apply() {
        return Long.parseLong(applyService.apply(client, paymentId, "사용하지 않아 환불").id());
    }

    private String text(String sql, Object... args) {
        return jdbc.queryForObject(sql, String.class, args);
    }
}
