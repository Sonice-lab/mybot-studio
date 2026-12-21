package com.ragdesk.platform.payment.service;

import java.util.Optional;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * #31 환불 연동 계약 (결제 모듈). #31 댓글 합의로 A(신청 시 결제 조회)·C(PG 환불 성공 후 결제 반영)를 이 클래스에 둔다.
 *
 * <p>잠금 순서: 호출자가 bot(실행 때는 bot → production_job)을 먼저 잠근 뒤 이 클래스가 결제 행을 잠근다.
 */
@Service
public class PaymentRefundSupport {

    private final JdbcTemplate jdbc;

    public PaymentRefundSupport(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 잠금 전에 결제의 챗봇 ID만 확인한다 (소유권 확인용). 결제 → 주문의 bot_id는 바뀌지 않아 잠그지 않는다.
     */
    public Optional<Long> findBotId(long paymentId) {
        return jdbc.query("""
                SELECT o.bot_id
                FROM payments p
                JOIN payment_orders o ON o.id = p.order_id
                WHERE p.id = ?
                """, (rs, rowNum) -> rs.getLong("bot_id"), paymentId)
            .stream().findFirst();
    }

    /**
     * 계약 A. 호출자가 챗봇을 잠근 뒤 같은 트랜잭션에서 호출한다.
     *
     * <p>결제 행만 FOR UPDATE로 잠가 최신 금액·환불액을 읽는다 (스냅샷이 아닌 최신 커밋 값).
     * 제작 결제면 이 결제로 결제 완료된 제작 작업(paid_payment_id)을 함께 돌려주고, 충전 결제면 job 칸은 null이다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<RefundablePayment> findRefundablePayment(long paymentId) {
        return jdbc.query("""
                SELECT p.id, p.amount, p.refunded_amount, p.status,
                       o.bot_id, o.kind, o.pg_payment_id,
                       j.id AS job_id, j.kind AS job_kind, j.status AS job_status
                FROM payments p
                JOIN payment_orders o ON o.id = p.order_id
                LEFT JOIN production_jobs j ON j.paid_payment_id = p.id
                WHERE p.id = ?
                FOR UPDATE OF p
                """, (rs, rowNum) -> new RefundablePayment(
                    rs.getLong("id"),
                    rs.getLong("bot_id"),
                    rs.getString("kind"),
                    rs.getString("status"),
                    rs.getLong("amount"),
                    rs.getLong("refunded_amount"),
                    rs.getString("pg_payment_id"),
                    rs.getObject("job_id", Long.class),
                    rs.getString("job_kind"),
                    rs.getString("job_status")),
                paymentId)
            .stream().findFirst();
    }

    /**
     * 계약 C. PG 환불 성공을 확인한 트랜잭션에서 호출한다 (호출자가 bot → production_job을 먼저 잠근 뒤).
     *
     * <p>결제 행의 환불액을 늘리고, 전액이면 REFUNDED, 일부면 PARTIALLY_REFUNDED로 바꾼다.
     * 결제 금액을 넘으면 아무것도 바꾸지 않고 IllegalStateException을 던져 호출자 트랜잭션을 롤백한다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void applyRefund(long paymentId, long amount) {
        if (amount < 1) {
            throw new IllegalArgumentException("환불 금액은 1원 이상이어야 합니다: " + amount);
        }
        // MySQL은 SET을 왼쪽부터 계산한다 → 상태를 먼저 정해야 바뀌기 전 환불액으로 판단한다
        int updated = jdbc.update("""
                UPDATE payments
                SET status = CASE WHEN refunded_amount + ? = amount THEN 'REFUNDED' ELSE 'PARTIALLY_REFUNDED' END,
                    refunded_amount = refunded_amount + ?
                WHERE id = ? AND refunded_amount + ? <= amount
                """, amount, amount, paymentId, amount);
        if (updated != 1) {
            throw new IllegalStateException("환불 금액을 반영할 수 없는 결제: " + paymentId + ", " + amount);
        }
    }

    /**
     * 조회 화면용 (#69 최초 환불 예상 금액). 잠그지 않는다: 보여 주기만 하고, 실행 때는 계약 A로 잠가 다시 읽는다.
     */
    public Map<Long, PaymentAmount> findAmounts(Collection<Long> paymentIds) {
        if (paymentIds.isEmpty()) {
            return Map.of(); // 빈 IN ()은 SQL 오류
        }
        String placeholders = String.join(",", Collections.nCopies(paymentIds.size(), "?"));
        return jdbc.query("SELECT id, amount, refunded_amount FROM payments WHERE id IN (" + placeholders + ")",
                (rs, rowNum) -> new PaymentAmount(rs.getLong("id"), rs.getLong("amount"), rs.getLong("refunded_amount")),
                paymentIds.toArray())
            .stream()
            .collect(Collectors.toMap(PaymentAmount::paymentId, amount -> amount));
    }

    public record PaymentAmount(long paymentId, long amount, long refundedAmount) {
        public long refundableAmount() {
            return amount - refundedAmount;
        }
    }

    /**
     * 환불 신청·실행에 필요한 결제 정보. 금액은 KRW 정수.
     *
     * @param orderKind 주문 종류 (PRODUCTION·TOKEN)
     * @param jobId     제작 결제면 이 결제로 결제 완료된 제작 작업 ID, 아니면 null
     */
    public record RefundablePayment(
        long paymentId,
        long botId,
        String orderKind,
        String status,
        long amount,
        long refundedAmount,
        String pgPaymentId,
        Long jobId,
        String jobKind,
        String jobStatus
    ) {
        public long refundableAmount() {
            return amount - refundedAmount;
        }
    }
}
