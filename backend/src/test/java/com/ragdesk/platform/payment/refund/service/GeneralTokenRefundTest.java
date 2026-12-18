package com.ragdesk.platform.payment.refund.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.ChatbotErrorCode;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.payment.refund.RefundErrorCode;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import com.ragdesk.platform.token.TokenTestFixture;
import com.ragdesk.platform.token.service.TokenGrantService;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

// 일반 토큰 환불 신청·취소·반려·승인 (#69 F-REF-004). 테스트 트랜잭션은 끝나면 롤백
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class GeneralTokenRefundTest {

    @Autowired private RefundApplyService applyService;
    @Autowired private RefundRequestService requestService;
    @Autowired private RefundReviewService reviewService;
    @Autowired private RefundRequestRepository requestRepository;
    @Autowired private ChatbotService chatbotService;
    @Autowired private TokenGrantService grantService;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager entityManager;

    private TokenTestFixture customer;
    private LoginUser client;
    private long paymentId;

    @BeforeEach
    void setUp() {
        customer = TokenTestFixture.create(jdbc);
        client = new LoginUser(customer.memberId, Role.CLIENT);
        paymentId = customer.createPayment("pay-general-" + UUID.randomUUID()); // 5,000원·50개
        chatbotService.lockBot(customer.botId); // 충전 확정 때처럼 챗봇을 잠그고 지급
        grantService.grantPurchased(customer.botId, paymentId, 50);
    }

    @Test
    void 쓰지_않은_충전_건이면_일반_토큰_환불로_접수하고_그_묶음만_잠근다() {
        long refundId = apply();

        assertThat(text("SELECT CONCAT(kind, ':', status) FROM refund_requests WHERE id = ?", refundId))
            .isEqualTo("GENERAL_TOKEN:REQUESTED");
        assertThat(text("SELECT CONCAT(amount, ':', quantity, ':', IF(lot_id IS NULL, 'N', 'Y')) "
            + "FROM refund_items WHERE refund_id = ?", refundId)).isEqualTo("5000:50:Y");
        assertThat(lotLocked()).isTrue();
        assertThat(text("SELECT refund_block FROM bots WHERE id = ?", customer.botId)).isEqualTo("0");
    }

    @Test
    void 한_개라도_쓴_충전_건은_신청할_수_없다() {
        jdbc.update("UPDATE token_lots SET available = 49, used = 1 WHERE payment_id = ?", paymentId);
        entityManager.clear(); // 지급 때 1차 캐시에 올라간 묶음 대신 DB 값을 읽게 함

        assertThatThrownBy(this::apply)
            .isInstanceOf(BusinessException.class)
            .extracting("errorCode").isEqualTo(RefundErrorCode.REFUND_NOT_ELIGIBLE);
    }

    @Test
    void 같은_충전_건을_두_번_신청할_수_없다() {
        apply();

        assertThatThrownBy(this::apply)
            .isInstanceOf(BusinessException.class)
            .extracting("errorCode").isEqualTo(RefundErrorCode.REFUND_NOT_ELIGIBLE);
    }

    @Test
    void 최초_환불_진행_중이면_신청할_수_없다() {
        jdbc.update("UPDATE bots SET refund_block = TRUE WHERE id = ?", customer.botId);
        entityManager.clear();

        assertThatThrownBy(this::apply)
            .isInstanceOf(BusinessException.class)
            .extracting("errorCode").isEqualTo(ChatbotErrorCode.REFUND_BLOCKED);
    }

    @Test
    void 취소하면_묶음_잠금을_푼다() {
        long refundId = apply();

        requestService.cancel(client, refundId);
        entityManager.flush();

        assertThat(text("SELECT status FROM refund_requests WHERE id = ?", refundId)).isEqualTo("CANCELED");
        assertThat(lotLocked()).isFalse();
    }

    @Test
    void 반려하면_묶음_잠금을_푼다() {
        long refundId = apply();

        reviewService.reject(admin(), refundId, "확인 결과 반려");
        entityManager.flush();

        assertThat(lotLocked()).isFalse();
    }

    @Test
    void 승인하면_묶음을_다시_확인하고_승인한다() {
        long refundId = apply();

        reviewService.approve(admin(), refundId);
        entityManager.flush();

        assertThat(text("SELECT status FROM refund_requests WHERE id = ?", refundId)).isEqualTo("APPROVED");
        assertThat(lotLocked()).isTrue();
    }

    @Test
    void 진행_중인_일반_토큰_환불은_최초_환불을_막고_끝난_건은_막지_않는다() {
        long refundId = apply();
        assertThat(requestRepository.findOpenForUpdate(customer.botId, RefundEligibilityService.CLOSED_STATUSES))
            .hasSize(1);

        jdbc.update("UPDATE refund_requests SET status = 'FAILED' WHERE id = ?", refundId);
        entityManager.clear();

        assertThat(requestRepository.findOpenForUpdate(customer.botId, RefundEligibilityService.CLOSED_STATUSES))
            .isEmpty();
    }

    @Test
    void 승인된_일반_토큰_환불은_실행_연결_전까지_실행_대상이_아니다() {
        long refundId = apply();
        reviewService.approve(admin(), refundId);
        entityManager.flush();

        assertThat(requestRepository.findExecutableIds(RefundStatus.APPROVED, Limit.of(100)))
            .doesNotContain(refundId);
    }

    private long apply() {
        long refundId = Long.parseLong(applyService.apply(client, paymentId, "사용하지 않아 환불").id());
        entityManager.flush();
        return refundId;
    }

    private LoginUser admin() {
        jdbc.update("""
            INSERT INTO members (issuer, subject, email, name, role, status)
            VALUES ('test', ?, 'admin@example.com', '운영자', 'ADMIN', 'ACTIVE')
            """, "admin-" + UUID.randomUUID());
        return new LoginUser(jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class), Role.ADMIN);
    }

    private boolean lotLocked() {
        return "1".equals(text("SELECT refund_locked FROM token_lots WHERE payment_id = ?", paymentId));
    }

    private String text(String sql, Object... args) {
        return jdbc.queryForObject(sql, String.class, args);
    }
}
