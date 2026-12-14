package com.ragdesk.platform.application.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.generator.EventType;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Objects;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "production_jobs")
public class ProductionJob {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 32)
    private ProductionJobStatus status;

    @Column(name = "bot_id", nullable = false)
    private Long botId;

    @Column(name = "room_id", nullable = false)
    private Long roomId;

    @Column(name = "kind", nullable = false, length = 16)
    private String kind;

    @Column(name = "open_slot")
    private Integer openSlot;

    @Column(name = "current_submission_id")
    private Long currentSubmissionId;

    @Column(name = "current_quote_id")
    private Long currentQuoteId;

    @Column(name = "candidate_setting_id")
    private Long candidateSettingId;

    @Column(name = "paid_payment_id", insertable = false, updatable = false)
    private Long paidPaymentId;

    @Generated(event = EventType.INSERT)
    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private Instant updatedAt;

    public static ProductionJob createInitial(Long botId, Long roomId) {
        ProductionJob job = new ProductionJob();
        job.botId = Objects.requireNonNull(botId, "botId");
        job.roomId = Objects.requireNonNull(roomId, "roomId");
        job.kind = "INITIAL";
        job.status = ProductionJobStatus.CONSULTING;
        job.openSlot = 1;
        return job;
    }

    public void changeStatus(ProductionJobStatus status) {
        this.status = status;
    }

    public void changeCurrentSubmission(Long submissionId) {
        this.currentSubmissionId = Objects.requireNonNull(submissionId, "submissionId");
    }

    public void changeCurrentQuote(Long quoteId) {
        this.currentQuoteId = Objects.requireNonNull(quoteId, "quoteId");
    }

    public void changeCandidateSetting(Long settingId) {
        this.candidateSettingId = Objects.requireNonNull(settingId, "settingId");
    }

    public void cancel() {
        this.status = ProductionJobStatus.CANCELED;
        this.openSlot = null;
    }
}
