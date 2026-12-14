package com.ragdesk.platform.application.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.generator.EventType;
import org.hibernate.type.SqlTypes;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "quotes")
public class Quote {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "job_id", nullable = false)
    private Long jobId;

    @Column(name = "submission_id", nullable = false)
    private Long submissionId;

    @Column(nullable = false)
    private int version;

    @Column(nullable = false)
    private long amount;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 32)
    private QuoteStatus status;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "agreed_at")
    private Instant agreedAt;

    @Column(name = "agreed_by")
    private Long agreedBy;

    @Column(name = "author_id", nullable = false)
    private Long authorId;

    @Generated(event = EventType.INSERT)
    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private Instant updatedAt;

    public static Quote offer(
        Long jobId,
        Long submissionId,
        int version,
        long amount,
        String reason,
        Long authorId,
        Instant expiresAt
    ) {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }

        String normalizedReason = Objects.requireNonNull(reason, "reason").strip();
        if (normalizedReason.isEmpty()) {
            throw new IllegalArgumentException("reason must not be blank");
        }

        Quote quote = new Quote();
        quote.jobId = Objects.requireNonNull(jobId, "jobId");
        quote.submissionId = Objects.requireNonNull(submissionId, "submissionId");
        quote.version = version;
        quote.amount = amount;
        quote.reason = normalizedReason;
        quote.authorId = Objects.requireNonNull(authorId, "authorId");
        quote.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
        quote.status = QuoteStatus.OFFERED;
        return quote;
    }

    public void agree(Long customerId, Instant agreedAt) {
        if (status != QuoteStatus.OFFERED) {
            throw new IllegalStateException("Only an offered quote can be agreed");
        }

        Long agreedBy = Objects.requireNonNull(customerId, "customerId");
        Instant agreementTime = Objects.requireNonNull(agreedAt, "agreedAt");

        this.agreedBy = agreedBy;
        this.agreedAt = agreementTime;
        this.status = QuoteStatus.AGREED;
    }

    public boolean canExpireAt(Instant now) {
        return (status == QuoteStatus.OFFERED || status == QuoteStatus.AGREED)
            && !now.isBefore(expiresAt);
    }

    public void expire(Instant now) {
        if (!canExpireAt(now)) {
            throw new IllegalStateException("Quote is not eligible for expiration");
        }

        this.status = QuoteStatus.EXPIRED;
    }
}
