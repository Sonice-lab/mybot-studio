package com.ragdesk.platform.account.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.dto.WithdrawalEligibilityView;
import com.ragdesk.platform.account.dto.WithdrawalEligibilityView.Blocker;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.payment.refund.service.RefundApplyService;
import com.ragdesk.platform.token.TokenTestFixture;
import com.ragdesk.platform.token.service.TokenGrantService;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

// 탈퇴 조건 확인 (#70 API-02-08). 테스트 트랜잭션은 끝나면 롤백
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class WithdrawalEligibilityServiceTest {

    @Autowired private WithdrawalEligibilityService service;
    @Autowired private RefundApplyService refundApplyService;
    @Autowired private ChatbotService chatbotService;
    @Autowired private TokenGrantService grantService;
    @Autowired private JdbcTemplate jdbc;

    private TokenTestFixture customer;
    private LoginUser client;

    @BeforeEach
    void setUp() {
        customer = TokenTestFixture.create(jdbc);
        client = new LoginUser(customer.memberId, Role.CLIENT);
        chatbotService.lockBot(customer.botId); // 지급 계약의 호출 조건
        grantService.grantBasic(customer.botId); // 기본 100개
    }

    @Test
    void 막는_조건이_없으면_탈퇴_가능하고_기본_토큰은_포기_대상이다() {
        WithdrawalEligibilityView view = service.check(client);

        assertThat(view.eligible()).isTrue();
        assertThat(view.blockers()).isEmpty();
        assertThat(view.forfeitSummary().basicTokens()).isEqualTo(100);
        assertThat(view.forfeitSummary().totalTokens()).isEqualTo(100);
    }

    @Test
    void 한_개도_쓰지_않은_충전_건은_막는_조건이고_포기_대상이_아니다() {
        long paymentId = charge();

        WithdrawalEligibilityView view = service.check(client);

        assertThat(view.eligible()).isFalse();
        assertThat(view.blockers()).containsExactly(
            new Blocker("REFUNDABLE_CHARGE", Long.toString(customer.botId), Long.toString(paymentId)));
        assertThat(view.forfeitSummary().paidTokens()).isZero();
    }

    @Test
    void 일부_사용한_충전_건은_포기_대상이다() {
        long paymentId = charge();
        jdbc.update("UPDATE token_lots SET available = 30, used = 20 WHERE payment_id = ?", paymentId);

        WithdrawalEligibilityView view = service.check(client);

        assertThat(view.eligible()).isTrue();
        assertThat(view.forfeitSummary().paidTokens()).isEqualTo(30);
        assertThat(view.forfeitSummary().totalTokens()).isEqualTo(130);
    }

    @Test
    void 환불_신청한_충전_건은_진행_중_환불로만_막고_포기_대상에서_뺀다() {
        long paymentId = charge();
        String refundId = refundApplyService.apply(client, paymentId, "사용하지 않아 환불").id();

        WithdrawalEligibilityView view = service.check(client);

        assertThat(view.blockers()).containsExactly(
            new Blocker("OPEN_REFUND", Long.toString(customer.botId), refundId));
        assertThat(view.forfeitSummary().paidTokens()).isZero();
    }

    @Test
    void 운영자는_조회할_수_없다() {
        assertThatThrownBy(() -> service.check(new LoginUser(customer.memberId, Role.ADMIN)))
            .isInstanceOf(BusinessException.class)
            .extracting("errorCode").isEqualTo(CommonErrorCode.FORBIDDEN);
    }

    @Test
    void 최초_환불로_종료된_챗봇의_남은_충전_토큰은_정산_대기로_막는다() {
        long paymentId = charge();
        // 최초 환불 완료 상태를 SQL로 맞춤 (실행 흐름은 RefundExecutionFacadeTest가 확인)
        jdbc.update("""
            INSERT INTO refund_requests (bot_id, kind, status, reason, auto_created, request_key)
            VALUES (?, 'INITIAL', 'COMPLETED', '테스트', FALSE, ?)
            """, customer.botId, "TEST:" + UUID.randomUUID());
        jdbc.update("UPDATE bots SET lifecycle = 'REVOKED' WHERE id = ?", customer.botId);

        WithdrawalEligibilityView view = service.check(client);

        assertThat(view.blockers()).containsExactly(
            new Blocker("SETTLEMENT_PENDING", Long.toString(customer.botId), Long.toString(paymentId)));
        assertThat(view.forfeitSummary().paidTokens()).isZero();
    }

    @Test
    void 끝나지_않은_제작_업무는_막는_조건이다() {
        jdbc.update("UPDATE production_jobs SET status = 'GENERATING' WHERE bot_id = ?", customer.botId);

        WithdrawalEligibilityView view = service.check(client);

        assertThat(view.eligible()).isFalse();
        assertThat(view.blockers()).extracting(Blocker::type).containsExactly("OPEN_JOB");
        assertThat(view.blockers().get(0).botId()).isNull();
    }

    @Test
    void 결과가_확정되지_않은_충전_주문은_만료가_지나도_막는_조건이다() {
        jdbc.update("""
            INSERT INTO payment_orders
                (bot_id, kind, amount, pg_payment_id, status, expires_at, token_quantity, product_name)
            VALUES (?, 'TOKEN', 5000, 'test-unknown-order', 'UNKNOWN',
                    TIMESTAMPADD(HOUR, -1, CURRENT_TIMESTAMP(6)), 50, '테스트 토큰 50개')
            """, customer.botId);

        WithdrawalEligibilityView view = service.check(client);

        assertThat(view.eligible()).isFalse();
        assertThat(view.blockers()).extracting(Blocker::type).containsExactly("PENDING_CHARGE");
    }

    // 충전 결제 5,000원·50개 지급 (setUp에서 챗봇을 이미 잠금)
    private long charge() {
        long paymentId = customer.createPayment("pay-withdrawal-" + UUID.randomUUID());
        grantService.grantPurchased(customer.botId, paymentId, 50);
        return paymentId;
    }
}
