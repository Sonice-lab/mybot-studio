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
@Table(name = "work_events")
public class WorkEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "job_id", nullable = false)
    private Long jobId;

    @Column(name = "actor_id")
    private Long actorId;

    @Column(name = "type", nullable = false, length = 64)
    private String type;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "from_status", length = 32)
    private ProductionJobStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "to_status", length = 32)
    private ProductionJobStatus toStatus;

    @Column(name = "reason", columnDefinition = "text")
    private String reason;

    @Column(name = "event_key", nullable = false, length = 160)
    private String eventKey;

    @Generated(event = EventType.INSERT)
    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    public static WorkEvent jobApplied(Long jobId, Long actorId) {
        WorkEvent event = new WorkEvent();
        event.jobId = Objects.requireNonNull(jobId, "jobId");
        event.actorId = Objects.requireNonNull(actorId, "actorId");
        event.type = "JOB_APPLIED";
        event.toStatus = ProductionJobStatus.CONSULTING;
        event.eventKey = "job-applied:" + event.jobId;
        return event;
    }

    public static WorkEvent submissionRequested(Long jobId, Long actorId) {
        WorkEvent event = new WorkEvent();
        event.jobId = Objects.requireNonNull(jobId, "jobId");
        event.actorId = Objects.requireNonNull(actorId, "actorId");
        event.type = "SUBMISSION_REQUESTED";
        event.toStatus = ProductionJobStatus.SUBMISSION_REQUIRED;
        event.eventKey = "SUBMISSION_REQUESTED:job:" + jobId;
        return event;
    }

    public static WorkEvent submissionReceived(
        Long jobId,
        Long actorId,
        Long submissionId,
        ProductionJobStatus fromStatus
    ) {
        WorkEvent event = new WorkEvent();
        event.jobId = Objects.requireNonNull(jobId, "jobId");
        event.actorId = Objects.requireNonNull(actorId, "actorId");
        event.type = "SUBMISSION_RECEIVED";
        event.fromStatus = Objects.requireNonNull(fromStatus, "fromStatus");
        event.toStatus = ProductionJobStatus.REVIEWING;
        event.eventKey = "SUBMISSION_RECEIVED:submission:"
            + Objects.requireNonNull(submissionId, "submissionId");
        return event;
    }

    public static WorkEvent revisionRequested(
        Long jobId,
        Long actorId,
        Long submissionId,
        String reason
    ) {
        WorkEvent event = new WorkEvent();
        event.jobId = Objects.requireNonNull(jobId, "jobId");
        event.actorId = Objects.requireNonNull(actorId, "actorId");
        event.type = "REVISION_REQUESTED";
        event.fromStatus = ProductionJobStatus.REVIEWING;
        event.toStatus = ProductionJobStatus.REVISION_REQUIRED;
        event.reason = Objects.requireNonNull(reason, "reason");
        event.eventKey = "REVISION_REQUESTED:submission:"
            + Objects.requireNonNull(submissionId, "submissionId");
        return event;
    }

    public static WorkEvent quoteRegistered(Long jobId, Long actorId, Long quoteId) {
        WorkEvent event = new WorkEvent();
        event.jobId = Objects.requireNonNull(jobId, "jobId");
        event.actorId = Objects.requireNonNull(actorId, "actorId");
        event.type = "QUOTE_REGISTERED";
        event.fromStatus = ProductionJobStatus.REVIEWING;
        event.toStatus = ProductionJobStatus.QUOTED;
        event.eventKey = "QUOTE_REGISTERED:quote:"
            + Objects.requireNonNull(quoteId, "quoteId");
        return event;
    }

    public static WorkEvent quoteAgreed(Long jobId, Long actorId, Long quoteId) {
        WorkEvent event = new WorkEvent();
        event.jobId = Objects.requireNonNull(jobId, "jobId");
        event.actorId = Objects.requireNonNull(actorId, "actorId");
        event.type = "QUOTE_AGREED";
        event.fromStatus = ProductionJobStatus.QUOTED;
        event.toStatus = ProductionJobStatus.QUOTED;
        event.eventKey = "QUOTE_AGREED:quote:"
            + Objects.requireNonNull(quoteId, "quoteId");
        return event;
    }

    public static WorkEvent quoteExpired(Long jobId, Long quoteId) {
        WorkEvent event = new WorkEvent();
        event.jobId = Objects.requireNonNull(jobId, "jobId");
        event.type = "QUOTE_EXPIRED";
        event.fromStatus = ProductionJobStatus.QUOTED;
        event.toStatus = ProductionJobStatus.QUOTE_EXPIRED;
        event.eventKey = "QUOTE_EXPIRED:quote:"
            + Objects.requireNonNull(quoteId, "quoteId");
        return event;
    }

    public static WorkEvent jobCanceled(
        Long jobId,
        Long actorId,
        ProductionJobStatus fromStatus,
        String reason
    ) {
        WorkEvent event = new WorkEvent();
        event.jobId = Objects.requireNonNull(jobId, "jobId");
        event.actorId = Objects.requireNonNull(actorId, "actorId");
        event.type = "JOB_CANCELED";
        event.fromStatus = Objects.requireNonNull(fromStatus, "fromStatus");
        event.toStatus = ProductionJobStatus.CANCELED;
        event.reason = reason;
        event.eventKey = "JOB_CANCELED:job:" + jobId;
        return event;
    }
}
