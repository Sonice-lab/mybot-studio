package com.ragdesk.platform.payment.repository;

import com.ragdesk.platform.payment.entity.PaymentOrder;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentOrderRepository extends JpaRepository<PaymentOrder, Long> {

    Optional<PaymentOrder> findByPgPaymentId(String pgPaymentId);

    @Query("select o.id from PaymentOrder o where o.pgPaymentId = :pgPaymentId")
    Optional<Long> findIdByPgPaymentId(@Param("pgPaymentId") String pgPaymentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from PaymentOrder o where o.id = :orderId")
    Optional<PaymentOrder> findByIdForUpdate(@Param("orderId") Long orderId);

    @Modifying(flushAutomatically = true)
    @Query("""
        update PaymentOrder o
        set o.status = 'EXPIRED', o.pendingSlot = null, o.updatedAt = :now
        where o.quoteId = :quoteId
          and o.status = 'CREATED'
          and o.pendingSlot = 1
          and o.approvalCommittedAt is null
          and o.expiresAt < :now
        """)
    int expireUnstartedQuoteOrders(@Param("quoteId") Long quoteId, @Param("now") Instant now);

    @Query("""
        select o.botId as botId, o.quoteId as quoteId
        from PaymentOrder o
        where o.id = :orderId
        """)
    Optional<ConfirmationTarget> findConfirmationTarget(@Param("orderId") Long orderId);

    interface ConfirmationTarget {
        Long getBotId();

        Long getQuoteId();
    }
}
