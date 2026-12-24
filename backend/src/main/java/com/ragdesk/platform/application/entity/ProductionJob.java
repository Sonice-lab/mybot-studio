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

    @Column(name = "paid_payment_id")
    private Long paidPaymentId;

    // #80 제작 불가 판정 전의 상태 (철회하면 이 상태로 돌아감). 판정 중이 아니면 null
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "resume_status", length = 32)
    private ProductionJobStatus resumeStatus;

    // #80 제작 불가 판정 횟수. 판정할 때마다 1 늘고, 환불 요청의 중복 방지 키에 쓰임
    @Column(name = "impossible_round", nullable = false)
    private int impossibleRound;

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

    public void recordPayment(Long paymentId) {
        paidPaymentId = Objects.requireNonNull(paymentId, "paymentId");
        status = ProductionJobStatus.PAID;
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

    /**
     * 제작 작업을 완료 상태로 바꾸고 진행 작업 슬롯을 해제한다.
     * 호출 서비스는 작업 행을 잠근 상태에서 완료 가능한지 먼저 검증한다.
     */
    public void complete() {
        this.status = ProductionJobStatus.COMPLETED;

        // 종료된 작업의 슬롯을 해제해 이후 같은 챗봇의 교체 작업을 열 수 있게 한다.
        this.openSlot = null;
    }

    /**
     * #31에서 제작 결제 전액 환불 성공을 반영한 작업을 종료한다.
     * 호출 서비스는 작업 잠금 아래 결제 연결과 REFUNDING 상태를 검증한다.
     */
    public void completeRefund() {
        this.status = ProductionJobStatus.REFUNDED;
        this.openSlot = null;
    }

    /**
     * #80 제작 불가로 판정한다. 판정 전 상태를 남겨 두고 판정 회차를 1 올린다.
     * 진행 슬롯은 그대로 둔다 (환불이 끝나 REFUNDED가 될 때 풀림).
     * 호출 서비스는 작업 행을 잠근 상태에서 판정 가능한 상태인지 먼저 검증한다.
     */
    public void markImpossible() {
        this.resumeStatus = this.status;
        this.status = ProductionJobStatus.IMPOSSIBLE;
        this.impossibleRound++;
    }

    /**
     * #80 제작 불가 판정을 철회하고 판정 전 상태로 되돌린다.
     * 호출 서비스는 작업 행을 잠근 상태에서 IMPOSSIBLE인지 검증한다.
     */
    public void resumeFromImpossible() {
        this.status = Objects.requireNonNull(this.resumeStatus, "resumeStatus");
        this.resumeStatus = null;
    }

    public void cancel() {
        this.status = ProductionJobStatus.CANCELED;
        this.openSlot = null;
    }
}
