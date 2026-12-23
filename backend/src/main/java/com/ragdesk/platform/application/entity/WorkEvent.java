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
import java.util.Map;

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

    // 이벤트 유형별로 필요한 부가 정보를 기존 detail JSON 컬럼에 보관한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "detail")
    private Map<String, Object> detail;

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
        event.detail = Map.of("submissionId", submissionId.toString());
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
        event.detail = Map.of("submissionId", submissionId.toString());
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
        event.detail = Map.of("quoteId", quoteId.toString());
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
        event.detail = Map.of("quoteId", quoteId.toString());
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
        event.detail = Map.of("quoteId", quoteId.toString());
        return event;
    }

    public static WorkEvent paymentConfirmed(Long jobId, Long paymentId) {
        WorkEvent event = new WorkEvent();
        event.jobId = Objects.requireNonNull(jobId, "jobId");
        event.type = "PAYMENT_CONFIRMED";
        event.fromStatus = ProductionJobStatus.QUOTED;
        event.toStatus = ProductionJobStatus.PAID;
        event.eventKey = "PAYMENT_CONFIRMED:payment:"
            + Objects.requireNonNull(paymentId, "paymentId");
        event.detail = Map.of("paymentId", paymentId.toString());
        return event;
    }

    /**
     * #46 최초 승인으로 제작이 완료됐다는 내부 업무 이력을 생성한다.
     *
     * @param jobId 완료된 제작 작업 ID
     * @param actorId 최초 승인을 수행한 운영자 ID
     * @param knowledgeVersionId 승인에 사용한 후보 지식 버전 ID
     * @param testRunId 해당 후보의 승인 근거가 된 자동 테스트 실행 ID
     * @param completedAt 서버 Clock으로 읽은 제작 완료 시각
     */
    public static WorkEvent jobCompleted(
        Long jobId,
        Long actorId,
        Long knowledgeVersionId,
        Long testRunId,
        Instant completedAt
    ) {
        WorkEvent event = new WorkEvent();
        event.jobId = Objects.requireNonNull(jobId, "jobId");
        event.actorId = Objects.requireNonNull(actorId, "actorId");
        event.type = "JOB_COMPLETED";
        event.fromStatus = ProductionJobStatus.INSPECTION;
        event.toStatus = ProductionJobStatus.COMPLETED;

        // 제작 완료 이력은 작업당 한 건이다. DB의 event_key 유일 제약이 중복 저장을 막는다.
        event.eventKey = "JOB_COMPLETED:job:" + event.jobId;

        // 승인 당시 후보와 테스트를 추적할 수 있도록 식별자와 완료 시각을 함께 남긴다.
        event.detail = Map.of(
            "knowledgeVersionId",
            Objects.requireNonNull(knowledgeVersionId, "knowledgeVersionId").toString(),
            "testRunId",
            Objects.requireNonNull(testRunId, "testRunId").toString(),
            "completedAt",
            Objects.requireNonNull(completedAt, "completedAt").toString()
        );
        return event;
    }

    // #80 제작 불가 판정. 판정 회차마다 1건 (철회 후 다시 판정하면 새 회차)
    public static WorkEvent impossibleJudged(
        Long jobId,
        Long actorId,
        ProductionJobStatus fromStatus,
        String reason,
        int round
    ) {
        WorkEvent event = new WorkEvent();
        event.jobId = Objects.requireNonNull(jobId, "jobId");
        event.actorId = Objects.requireNonNull(actorId, "actorId");
        event.type = "JOB_IMPOSSIBLE";
        event.fromStatus = Objects.requireNonNull(fromStatus, "fromStatus");
        event.toStatus = ProductionJobStatus.IMPOSSIBLE;
        event.reason = reason;
        event.eventKey = "JOB_IMPOSSIBLE:job:" + jobId + ":round:" + round;
        return event;
    }

    // #80 제작 불가 판정 철회. 판정한 회차마다 1건, toStatus는 되돌아간 상태
    public static WorkEvent impossibleWithdrawn(
        Long jobId,
        Long actorId,
        ProductionJobStatus toStatus,
        String reason,
        int round
    ) {
        WorkEvent event = new WorkEvent();
        event.jobId = Objects.requireNonNull(jobId, "jobId");
        event.actorId = Objects.requireNonNull(actorId, "actorId");
        event.type = "JOB_IMPOSSIBLE_WITHDRAWN";
        event.fromStatus = ProductionJobStatus.IMPOSSIBLE;
        event.toStatus = Objects.requireNonNull(toStatus, "toStatus");
        event.reason = reason;
        event.eventKey = "JOB_IMPOSSIBLE_WITHDRAWN:job:" + jobId + ":round:" + round;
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
