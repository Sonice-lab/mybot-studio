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
@Table(name = "payment_orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentOrder {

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
}
