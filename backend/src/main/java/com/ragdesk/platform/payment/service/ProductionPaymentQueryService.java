package com.ragdesk.platform.payment.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class ProductionPaymentQueryService {

    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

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
    public Optional<OrderSummary> findPendingOrderForJob(
        Long jobId,
        Long botId,
        Long currentQuoteId
    ) {
        return jdbcTemplate.query("""
        SELECT payment_order.id,
               payment_order.quote_id,
               payment_order.status,
               payment_order.amount,
               payment_order.currency,
               payment_order.expires_at
        FROM payment_orders payment_order
        JOIN quotes quote ON quote.id = payment_order.quote_id
        WHERE quote.job_id = ?
          AND payment_order.bot_id = ?
          AND (
              payment_order.status IN ('PENDING', 'UNKNOWN')
              OR (
                  payment_order.quote_id = ?
                  AND payment_order.status = 'CREATED'
              )
          )
        ORDER BY
            CASE
                WHEN payment_order.status IN ('PENDING', 'UNKNOWN') THEN 0
                ELSE 1
            END,
            payment_order.pending_slot DESC,
            payment_order.created_at DESC,
            payment_order.id DESC
        LIMIT 1
        """, (row, rowNum) -> new OrderSummary(
                row.getString("id"),
                row.getString("quote_id"),
                row.getString("status"),
                row.getLong("amount"),
                row.getString("currency"),
                row.getObject("expires_at", LocalDateTime.class)
                    .toInstant(ZoneOffset.UTC)
            ), jobId, botId, currentQuoteId)
            .stream()
            .findFirst();
    }

    /**
     * 제작 작업의 현재 주문 상태를 기준으로 결제 허용 동작을 조회한다.
     * 만료된 미승인 주문의 실제 상태 변경은 신규 주문 생성 API에서 수행한다.
     */
    @Transactional(readOnly = true)
    public PaymentActions resolvePaymentActions(
        Long jobId,
        Long botId,
        Long currentQuoteId
    ) {
        Instant now = clock.instant();
        Instant orderCreationTime = now.truncatedTo(ChronoUnit.MICROS);

        List<OrderActionState> orders = jdbcTemplate.query("""
        SELECT payment_order.bot_id,
               payment_order.quote_id,
               payment_order.status,
               payment_order.pending_slot,
               payment_order.approval_committed_at,
               payment_order.expires_at
        FROM payment_orders payment_order
        JOIN quotes quote ON quote.id = payment_order.quote_id
        WHERE quote.job_id = ?
          AND (
              payment_order.pending_slot = 1
              OR payment_order.status IN ('CREATED', 'PENDING', 'UNKNOWN')
          )
        """, (row, rowNum) -> {
            LocalDateTime approvalCommittedAt = row.getObject(
                "approval_committed_at", LocalDateTime.class
            );

            return new OrderActionState(
                row.getObject("bot_id", Long.class),
                row.getObject("quote_id", Long.class),
                row.getString("status"),
                row.getObject("pending_slot", Integer.class),
                approvalCommittedAt == null
                    ? null
                    : approvalCommittedAt.toInstant(ZoneOffset.UTC),
                row.getObject("expires_at", LocalDateTime.class)
                    .toInstant(ZoneOffset.UTC)
            );
        }, jobId);

        boolean canCreateOrder = currentQuoteId != null
            && orders.stream().allMatch(order ->
            currentQuoteId.equals(order.quoteId())
                && "CREATED".equals(order.status())
                && Integer.valueOf(1).equals(order.pendingSlot())
                && order.approvalCommittedAt() == null
                && PaymentOrderActionPolicy.isExpired(
                order.expiresAt(), orderCreationTime
            )
        );

        boolean canContinuePayment = orders.stream().anyMatch(order ->
            botId.equals(order.botId())
                && order.quoteId().equals(currentQuoteId)
                && PaymentOrderActionPolicy.canContinue(
                order.status(),
                order.pendingSlot(),
                order.approvalCommittedAt(),
                order.expiresAt(),
                now
            )
        );

        boolean canCheckPaymentResult = orders.stream().anyMatch(order ->
            botId.equals(order.botId())
                && PaymentOrderActionPolicy.canCheckResult(order.status())
        );

        return new PaymentActions(
            canCreateOrder,
            canContinuePayment,
            canCheckPaymentResult
        );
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

    public record PaymentActions(
        boolean canCreateOrder,
        boolean canContinuePayment,
        boolean canCheckPaymentResult
    ) {
    }

    private record OrderActionState(
        Long botId,
        Long quoteId,
        String status,
        Integer pendingSlot,
        Instant approvalCommittedAt,
        Instant expiresAt
    ) {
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
