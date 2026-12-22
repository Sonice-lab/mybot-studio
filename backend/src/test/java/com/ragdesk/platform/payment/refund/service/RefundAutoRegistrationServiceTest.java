package com.ragdesk.platform.payment.refund.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.payment.ProductionPaymentFixture;
import com.ragdesk.platform.payment.refund.RefundErrorCode;
import com.ragdesk.platform.token.TokenTestFixture;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// 환불 자동 등록·철회 계약 (#69). 호출자 트랜잭션 역할은 테스트 트랜잭션이 하고, 끝나면 롤백됨
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class RefundAutoRegistrationServiceTest {

    @Autowired
    private RefundAutoRegistrationService service;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    private TokenTestFixture customer;
    private long jobId;
    private long paymentId;

    @BeforeEach
    void setUp() {
        customer = TokenTestFixture.create(jdbc);
        paymentId = ProductionPaymentFixture.create(jdbc, customer.botId, 15000);
        jobId = jdbc.queryForObject("SELECT id FROM production_jobs WHERE bot_id = ?", Long.class, customer.botId);
        // 제작 불가 판정은 완료 전 작업에서 일어남
        jdbc.update("UPDATE production_jobs SET status = 'IMPOSSIBLE' WHERE id = ?", jobId);
    }

    @Test
    void 제작_불가_판정이면_자동_등록_요청_1건과_결제_전액_항목을_만들고_챗봇을_차단한다() {
        long refundId = service.registerImpossible(customer.botId, jobId, 1, paymentId, "자료 손상");
        entityManager.flush();

        assertThat(text("""
            SELECT CONCAT(kind, ':', status, ':', auto_created, ':', IFNULL(requester_id, '-'))
            FROM refund_requests WHERE id = ?
            """, refundId)).isEqualTo("INITIAL:REQUESTED:1:-");
        assertThat(text("SELECT CONCAT(payment_id, ':', amount) FROM refund_items WHERE refund_id = ?", refundId))
            .isEqualTo(paymentId + ":15000");
        assertThat(refundBlock()).isTrue();
    }

    @Test
    void 같은_판정이_두_번_와도_요청은_1건이다() {
        long first = service.registerImpossible(customer.botId, jobId, 1, paymentId, "자료 손상");
        long second = service.registerImpossible(customer.botId, jobId, 1, paymentId, "자료 손상");
        entityManager.flush();

        assertThat(second).isEqualTo(first);
        assertThat(text("SELECT COUNT(*) FROM refund_requests WHERE bot_id = ?", customer.botId)).isEqualTo("1");
    }

    @Test
    void 이미_등록된_판정은_환불이_끝난_뒤_다시_와도_기존_ID를_돌려준다() {
        long first = service.registerImpossible(customer.botId, jobId, 1, paymentId, "자료 손상");
        jdbc.update("UPDATE payments SET status = 'REFUNDED', refunded_amount = amount WHERE id = ?", paymentId);

        long second = service.registerImpossible(customer.botId, jobId, 1, paymentId, "자료 손상");

        assertThat(second).isEqualTo(first);
    }

    @Test
    void 다른_작업의_결제면_등록하지_않는다() {
        assertThatThrownBy(() -> service.registerImpossible(customer.botId, jobId + 999, 1, paymentId, "자료 손상"))
            .isInstanceOf(BusinessException.class)
            .extracting("errorCode").isEqualTo(RefundErrorCode.REFUND_NOT_ELIGIBLE);
    }

    @Test
    void PG_시작_전_철회면_요청을_끝내고_차단을_푼다() {
        long refundId = service.registerImpossible(customer.botId, jobId, 1, paymentId, "자료 손상");

        service.withdrawImpossible(customer.botId, jobId, 1);
        entityManager.flush();

        assertThat(text("SELECT status FROM refund_requests WHERE id = ?", refundId)).isEqualTo("WITHDRAWN");
        assertThat(refundBlock()).isFalse();
    }

    @Test
    void PG_시작_후_철회는_거절한다() {
        long refundId = service.registerImpossible(customer.botId, jobId, 1, paymentId, "자료 손상");
        entityManager.flush();
        jdbc.update("""
            UPDATE refund_requests SET status = 'PROCESSING', pg_started_at = CURRENT_TIMESTAMP(6) WHERE id = ?
            """, refundId);
        entityManager.clear(); // 1차 캐시의 옛 상태 대신 DB 값을 읽게 함

        assertThatThrownBy(() -> service.withdrawImpossible(customer.botId, jobId, 1))
            .isInstanceOf(BusinessException.class)
            .extracting("errorCode").isEqualTo(CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 철회_후_다시_판정하면_새_회차로_새_요청을_만든다() {
        long first = service.registerImpossible(customer.botId, jobId, 1, paymentId, "자료 손상");
        service.withdrawImpossible(customer.botId, jobId, 1);

        long second = service.registerImpossible(customer.botId, jobId, 2, paymentId, "다시 판정");
        entityManager.flush();

        assertThat(second).isNotEqualTo(first);
        assertThat(refundBlock()).isTrue();
    }

    @Test
    void 지연_결제는_LATE_PAYMENT로_1건만_만들고_차단하지_않는다() {
        long first = service.registerLatePayment(customer.botId, jobId, paymentId);
        long second = service.registerLatePayment(customer.botId, jobId, paymentId);
        entityManager.flush();

        assertThat(second).isEqualTo(first);
        assertThat(text("SELECT CONCAT(kind, ':', auto_created) FROM refund_requests WHERE id = ?", first))
            .isEqualTo("LATE_PAYMENT:1");
        assertThat(refundBlock()).isFalse();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void 트랜잭션_밖에서_부르면_거절한다() {
        assertThatThrownBy(() -> service.registerLatePayment(1L, null, 1L))
            .isInstanceOf(IllegalTransactionStateException.class);
    }

    private boolean refundBlock() {
        return Boolean.TRUE.equals(
            jdbc.queryForObject("SELECT refund_block FROM bots WHERE id = ?", Boolean.class, customer.botId));
    }

    private String text(String sql, Object... args) {
        return jdbc.queryForObject(sql, String.class, args);
    }
}
