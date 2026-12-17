package com.ragdesk.platform.payment.repository;

import com.ragdesk.platform.payment.entity.Payment;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    String PAYMENT_QUERY_ROW = """
        select new com.ragdesk.platform.payment.repository.PaymentQueryRow(
            p.id, p.orderId, o.botId, o.kind, o.productName, p.amount,
            o.currency, p.paidAt, p.status, p.refundedAmount, p.createdAt)
        from Payment p
        join PaymentOrder o on o.id = p.orderId
        """;

    String PAGE_BOUNDARY = """
        (:firstPage = true
            or p.createdAt < :cursorCreatedAt
            or (p.createdAt = :cursorCreatedAt and p.id < :cursorId))
        order by p.createdAt desc, p.id desc
        """;

    Optional<Payment> findByOrderId(Long orderId);

    @Query(PAYMENT_QUERY_ROW + "where " + PAGE_BOUNDARY)
    List<PaymentQueryRow> findOperatorPaymentPage(
        @Param("firstPage") boolean firstPage,
        @Param("cursorCreatedAt") Instant cursorCreatedAt,
        @Param("cursorId") long cursorId,
        Limit limit
    );

    @Query(PAYMENT_QUERY_ROW + "where o.botId in :botIds and " + PAGE_BOUNDARY)
    List<PaymentQueryRow> findCustomerPaymentPage(
        @Param("botIds") List<Long> botIds,
        @Param("firstPage") boolean firstPage,
        @Param("cursorCreatedAt") Instant cursorCreatedAt,
        @Param("cursorId") long cursorId,
        Limit limit
    );

    @Query(PAYMENT_QUERY_ROW + "where p.id = :paymentId")
    Optional<PaymentQueryRow> findPaymentQueryRowById(@Param("paymentId") Long paymentId);
}
