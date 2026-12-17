package com.ragdesk.platform.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "payment_orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentOrder {

    private static final Duration ORDER_VALIDITY = Duration.ofMinutes(30);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Column(nullable = false, updatable = false)
    private Long botId;

    @Column(updatable = false)
    private Long quoteId;

    @Column(nullable = false, updatable = false, length = 16)
    private String kind;

    @Column(nullable = false, updatable = false)
    private long amount;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(nullable = false, updatable = false, length = 128)
    private String pgPaymentId;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(nullable = false, updatable = false)
    private Instant expiresAt;

    private Integer pendingSlot;

    private Instant approvalCommittedAt;

    @Column(updatable = false)
    private Integer tokenQuantity;

    @Column(nullable = false, updatable = false, length = 200)
    private String productName;

    public static PaymentOrder create(
        Long botId,
        Long quoteId,
        String kind,
        long amount,
        String currency,
        String pgPaymentId,
        Integer tokenQuantity,
        String productName,
        Instant now
    ) {
        PaymentOrder order = new PaymentOrder();
        order.botId = botId;
        order.quoteId = quoteId;
        order.kind = kind;
        order.amount = amount;
        order.currency = currency;
        order.pgPaymentId = pgPaymentId;
        order.tokenQuantity = tokenQuantity;
        order.productName = productName;
        order.status = "CREATED";
        order.pendingSlot = 1;
        order.expiresAt = now.plus(ORDER_VALIDITY);
        order.createdAt = now;
        order.updatedAt = now;
        return order;
    }

    public void startApproval(Instant approvalTime) {
        approvalCommittedAt = approvalTime;
        updatedAt = approvalTime;
        status = "PENDING";
    }

    public void completePayment(Instant now) {
        status = "PAID";
        pendingSlot = null;
        updatedAt = now;
    }

    public void failPayment(Instant now) {
        status = "FAILED";
        pendingSlot = null;
        updatedAt = now;
    }
}
