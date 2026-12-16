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
@Table(name = "pg_events")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PgEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Column(nullable = false, updatable = false)
    private Long orderId;

    @Column(nullable = false, updatable = false, length = 200)
    private String providerEventKey;

    @Column(nullable = false, updatable = false, length = 64)
    private String eventType;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(nullable = false, updatable = false)
    private Instant receivedAt;

    private Instant processedAt;

    public static PgEvent receive(Long orderId, String eventKey, String eventType, Instant now) {
        PgEvent event = new PgEvent();
        event.orderId = orderId;
        event.providerEventKey = eventKey;
        event.eventType = eventType;
        event.status = "RECEIVED";
        event.receivedAt = now;
        event.createdAt = now;
        event.updatedAt = now;
        return event;
    }

    public void startProcessing(Instant now) {
        status = "PROCESSING";
        updatedAt = now;
    }

    public void markProcessed(Instant now) {
        status = "PROCESSED";
        processedAt = now;
        updatedAt = now;
    }

    public void markFailed(Instant now) {
        status = "FAILED";
        updatedAt = now;
    }
}
