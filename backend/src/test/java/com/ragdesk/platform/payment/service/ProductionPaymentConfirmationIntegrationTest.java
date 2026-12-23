package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.external.payment.PgPayment;
import com.ragdesk.platform.global.external.payment.PgStatus;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import com.ragdesk.platform.token.TokenTestFixture;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class ProductionPaymentConfirmationIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PaymentOrderRepository orders;

    @Autowired
    private PaymentConfirmationTx confirmation;

    @Test
    void 제작_결제를_두번_확정해도_생성_실행과_결제_이력은_한건이다() {
        TokenTestFixture customer = TokenTestFixture.create(jdbc);
        Long jobId = jdbc.queryForObject(
            "SELECT id FROM production_jobs WHERE bot_id = ?", Long.class, customer.botId
        );
        Long submissionId = jdbc.queryForObject(
            "SELECT id FROM submissions WHERE job_id = ?", Long.class, jobId
        );

        String subject = UUID.randomUUID().toString();
        jdbc.update("""
            INSERT INTO members (issuer, subject, email, role, status)
            VALUES ('test', ?, ?, 'ADMIN', 'ACTIVE')
            """, subject, subject + "@example.com");
        Long adminId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        jdbc.update("""
            INSERT INTO quotes (
                job_id, submission_id, version, amount, reason, status,
                expires_at, agreed_at, agreed_by, author_id
            )
            VALUES (?, ?, 1, 15000, '제작 결제 테스트', 'AGREED',
                    UTC_TIMESTAMP(6) + INTERVAL 1 DAY, UTC_TIMESTAMP(6), ?, ?)
            """, jobId, submissionId, customer.memberId, adminId);
        Long quoteId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        jdbc.update("""
            UPDATE production_jobs
            SET status = 'QUOTED', current_quote_id = ?, current_submission_id = ?
            WHERE id = ?
            """, quoteId, submissionId, jobId);

        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        PaymentOrder order = PaymentOrder.create(
            customer.botId, quoteId, "PRODUCTION", 15000L, "KRW",
            "pay-" + UUID.randomUUID(), null, "챗봇 제작", now
        );
        order.startApproval(now);
        orders.saveAndFlush(order);

        PgPayment lookup = new PgPayment(
            order.getPgPaymentId(), PgStatus.SUCCEEDED, 15000L, "KRW",
            "tx-" + UUID.randomUUID(), now
        );

        Long paymentId = confirmation.confirm(order.getId(), lookup, lookup).orElseThrow();
        assertThat(confirmation.confirm(order.getId(), lookup, null)).contains(paymentId);
        orders.flush();

        assertThat(jdbc.queryForObject(
            "SELECT paid_payment_id FROM production_jobs WHERE id = ?", Long.class, jobId
        )).isEqualTo(paymentId);
        assertThat(jdbc.queryForObject(
            "SELECT status FROM production_jobs WHERE id = ?", String.class, jobId
        )).isEqualTo("PAID");
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM payments WHERE order_id = ?", Long.class, order.getId()
        )).isEqualTo(1L);
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM generation_runs WHERE job_id = ?", Long.class, jobId
        )).isEqualTo(1L);
        assertThat(jdbc.queryForObject("""
            SELECT COUNT(*) FROM work_events WHERE job_id = ? AND type = 'PAYMENT_CONFIRMED'
            """, Long.class, jobId)).isEqualTo(1L);

        // 결제 완료 알림: 고객 1건(대상은 결제), 운영자 1건(대상은 제작 작업) - 두 번 확정해도 중복 없음
        assertThat(jdbc.queryForObject("""
            SELECT COUNT(*) FROM notifications
            WHERE member_id = ? AND type = 'PAYMENT_COMPLETED'
              AND target_type = 'PAYMENT' AND target_id = ?
            """, Long.class, customer.memberId, paymentId)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("""
            SELECT COUNT(*) FROM notifications
            WHERE member_id = ? AND type = 'PAYMENT_RECEIVED'
              AND target_type = 'PRODUCTION_JOB' AND target_id = ?
            """, Long.class, adminId, jobId)).isEqualTo(1L);
    }
}
