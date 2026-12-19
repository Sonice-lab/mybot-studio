package com.ragdesk.platform.payment.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class ProductionPaymentQueryService {

    private final JdbcTemplate jdbcTemplate;

    // 실제 취소 호출자는 같은 트랜잭션에서 제작 작업의 쓰기 잠금을 먼저 획득한다.
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean hasUnresolvedOrder(Long jobId) {
        return existsUnresolvedOrder(jobId);
    }

    // 상세에서 취소 버튼 표시 여부를 계산할 때 현재 주문 상태를 읽는다.
    @Transactional(readOnly = true)
    public boolean hasUnresolvedOrderForDisplay(Long jobId) {
        return existsUnresolvedOrder(jobId);
    }

    private boolean existsUnresolvedOrder(Long jobId) {
        Boolean exists = jdbcTemplate.queryForObject("""
            SELECT EXISTS (
                SELECT 1
                FROM quotes quote
                JOIN payment_orders payment_order
                    ON payment_order.quote_id = quote.id
                WHERE quote.job_id = ?
                  AND (
                      payment_order.pending_slot = 1
                      OR payment_order.status IN ('CREATED', 'PENDING', 'UNKNOWN')
                  )
            )
            """, Boolean.class, jobId);

        return Boolean.TRUE.equals(exists);
    }

    @Transactional(readOnly = true)
    public Optional<OrderSummary> findPendingOrder(Long quoteId) {
        if (quoteId == null) {
            return Optional.empty();
        }

        return jdbcTemplate.query("""
            SELECT id, quote_id, status, amount, currency, expires_at
            FROM payment_orders
            WHERE quote_id = ?
              AND status IN ('CREATED', 'PENDING', 'UNKNOWN')
            ORDER BY pending_slot DESC, created_at DESC, id DESC
            LIMIT 1
            """, (row, rowNum) -> new OrderSummary(
                row.getString("id"),
                row.getString("quote_id"),
                row.getString("status"),
                row.getLong("amount"),
                row.getString("currency"),
                row.getObject("expires_at", LocalDateTime.class)
                    .toInstant(ZoneOffset.UTC)
            ), quoteId)
            .stream()
            .findFirst();
    }

    @Transactional(readOnly = true)
    public Optional<PaymentSummary> findPaymentSummary(Long paymentId) {
        if (paymentId == null) {
            return Optional.empty();
        }

        return jdbcTemplate.query("""
            SELECT payment.id, payment.order_id, payment.status, payment.amount,
                   payment_order.currency, payment.paid_at
            FROM payments payment
            JOIN payment_orders payment_order ON payment_order.id = payment.order_id
            WHERE payment.id = ?
            """, (row, rowNum) -> new PaymentSummary(
                row.getString("id"),
                row.getString("order_id"),
                row.getString("status"),
                row.getLong("amount"),
                row.getString("currency"),
                row.getObject("paid_at", LocalDateTime.class)
                    .toInstant(ZoneOffset.UTC)
            ), paymentId)
            .stream()
            .findFirst();
    }

    @Transactional(readOnly = true)
    public boolean belongsToJob(Long paymentId, Long jobId) {
        Boolean exists = jdbcTemplate.queryForObject("""
        SELECT EXISTS (
            SELECT 1
            FROM payments payment
            JOIN payment_orders payment_order
                ON payment_order.id = payment.order_id
            JOIN quotes quote
                ON quote.id = payment_order.quote_id
            WHERE payment.id = ?
              AND quote.job_id = ?
        )
        """, Boolean.class, paymentId, jobId);

        return Boolean.TRUE.equals(exists);
    }

    public record OrderSummary(
        String id,
        String quoteId,
        String status,
        long amount,
        String currency,
        Instant expiresAt
    ) {
    }

    public record PaymentSummary(
        String id,
        String orderId,
        String status,
        long amount,
        String currency,
        Instant paidAt
    ) {
    }
}
