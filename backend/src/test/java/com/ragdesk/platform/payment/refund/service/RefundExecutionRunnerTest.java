package com.ragdesk.platform.payment.refund.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.global.external.payment.PgRefund;
import com.ragdesk.platform.global.external.payment.PgStatus;
import com.ragdesk.platform.payment.ProductionPaymentFixture;
import com.ragdesk.platform.token.TokenTestFixture;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

// 승인된 환불을 모아 실행 (#31 4차). Facade 테스트와 같은 설정(PG Mock)이라 같은 실행 환경을 다시 씀
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class RefundExecutionRunnerTest {

    @Autowired
    private RefundExecutionRunner runner;

    @Autowired
    private RefundApplyService applyService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private PaymentGateway gateway;

    private final List<TokenTestFixture> customers = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (TokenTestFixture customer : customers) {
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
    }

    @Test
    void 승인된_환불만_실행하고_한_건이_오류여도_나머지는_실행한다() {
        given(gateway.refund(anyString(), anyLong(), anyString()))
            .willReturn(new PgRefund("pg", PgStatus.SUCCEEDED, 15000));

        long broken = applyAndApprove();   // 시작 전 오류가 날 건
        long normal = applyAndApprove();   // 정상 실행될 건
        long waiting = apply();            // 아직 승인 전 → 건드리면 안 됨

        // 미환불액을 항목 금액과 다르게 만들어 TX A에서 오류 → 이 건만 승인 상태로 남아야 함
        jdbc.update("""
            UPDATE payments p JOIN refund_items i ON i.payment_id = p.id
            SET p.refunded_amount = 1000 WHERE i.refund_id = ?
            """, broken);

        runner.runOnce();

        assertThat(status(broken)).isEqualTo("APPROVED");
        assertThat(status(normal)).isEqualTo("COMPLETED");
        assertThat(status(waiting)).isEqualTo("REQUESTED");
    }

    private long applyAndApprove() {
        long refundId = apply();
        jdbc.update("UPDATE refund_requests SET status = 'APPROVED', approved_at = CURRENT_TIMESTAMP(6) WHERE id = ?",
            refundId);
        return refundId;
    }

    private long apply() {
        TokenTestFixture customer = TokenTestFixture.create(jdbc);
        customers.add(customer);
        long paymentId = ProductionPaymentFixture.create(jdbc, customer.botId, 15000);
        return Long.parseLong(applyService.apply(
            new LoginUser(customer.memberId, Role.CLIENT), paymentId, "스케줄러 테스트").id());
    }

    private String status(long refundId) {
        return jdbc.queryForObject("SELECT status FROM refund_requests WHERE id = ?", String.class, refundId);
    }
}
