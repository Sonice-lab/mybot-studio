package com.ragdesk.platform.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "payments")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Column(nullable = false, updatable = false)
    private Long orderId;

    @Column(updatable = false, length = 128)
    private String pgTransactionId;

    @Column(nullable = false, updatable = false)
    private long amount;

    @Column(nullable = false)
    private long refundedAmount;

    @Column(nullable = false, updatable = false)
    private Instant paidAt;

    @Column(nullable = false, length = 32)
    private String status;

    public static Payment confirmed(
        Long orderId, String pgTransactionId, long amount, Instant paidAt, Instant now
    ) {
        Payment payment = new Payment();
        payment.orderId = orderId;
        payment.pgTransactionId = pgTransactionId;
        payment.amount = amount;
        payment.refundedAmount = 0;
        payment.paidAt = paidAt;
        payment.status = "PAID";
        payment.createdAt = now;
        payment.updatedAt = now;
        return payment;
    }
}
