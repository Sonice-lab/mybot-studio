package com.ragdesk.platform.payment.refund.entity;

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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

// refund_requests — 환불 요청 1건 (#31). 중복 방지: UK(request_key)
// 다른 모듈(chatbot·application·account)은 연관 대신 ID로 참조 (팀 규칙)
@Entity
@Table(name = "refund_requests")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RefundRequest {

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
    private Long jobId;

    // 고객 신청이면 신청자, 시스템 자동 등록(P1)이면 NULL
    @Column(updatable = false)
    private Long requesterId;

    private Long approverId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, updatable = false, length = 32)
    private RefundKind kind;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 32)
    private RefundStatus status;

    @Column(nullable = false, columnDefinition = "text")
    private String reason;

    @Column(nullable = false, updatable = false)
    private boolean autoCreated;

    private Instant approvedAt;

    // 최초 PG 실행 선점 커밋 시 기록, 이후 바뀌지 않음 (ERD 4.27)
    private Instant pgStartedAt;

    @Column(nullable = false, updatable = false, length = 128)
    private String requestKey;

    // 고객 신청 (1차: API-07-01). 처음 상태는 REQUESTED
    public static RefundRequest requestByCustomer(long botId, Long jobId, long requesterId, RefundKind kind,
                                                  String reason, String requestKey, Instant now) {
        RefundRequest request = new RefundRequest();
        request.botId = botId;
        request.jobId = jobId;
        request.requesterId = requesterId;
        request.kind = kind;
        request.status = RefundStatus.REQUESTED;
        request.reason = reason;
        request.autoCreated = false;
        request.requestKey = requestKey;
        request.createdAt = now;
        request.updatedAt = now;
        return request;
    }

    // 시스템 자동 등록 (#69: 제작 불가 #80, 지연 결제 #75). 신청자 없음, 처음 상태는 REQUESTED
    // 고객 취소·운영자 반려는 isRejectable()이 autoCreated로 막음
    public static RefundRequest requestBySystem(long botId, Long jobId, RefundKind kind,
                                                String reason, String requestKey, Instant now) {
        RefundRequest request = new RefundRequest();
        request.botId = botId;
        request.jobId = jobId;
        request.requesterId = null;
        request.kind = kind;
        request.status = RefundStatus.REQUESTED;
        request.reason = reason;
        request.autoCreated = true;
        request.requestKey = requestKey;
        request.createdAt = now;
        request.updatedAt = now;
        return request;
    }

    public boolean isRequested() {
        return status == RefundStatus.REQUESTED;
    }

    // 반려 가능: 고객 신청 건만 (자동 등록·지연 결제는 반려 불가, P1 #69 규칙을 미리 막아 둠)
    public boolean isRejectable() {
        return isRequested() && !autoCreated && kind != RefundKind.LATE_PAYMENT;
    }

    // 승인만 기록. PG 실행은 별도 (상세설계 11장 "approve only")
    public void approve(long approverId, Instant now) {
        requireStatus(RefundStatus.REQUESTED);
        this.status = RefundStatus.APPROVED;
        this.approverId = approverId;
        this.approvedAt = now;
        this.updatedAt = now;
    }

    public void reject(Instant now) {
        if (!isRejectable()) {
            throw new IllegalStateException("반려할 수 없는 환불 요청: " + id + " " + status);
        }
        this.status = RefundStatus.REJECTED;
        this.updatedAt = now;
    }

    // 서비스가 먼저 확인하고 BusinessException을 던짐. 여기는 잘못 부른 코드를 잡는 마지막 안전장치
    private void requireStatus(RefundStatus expected) {
        if (status != expected) {
            throw new IllegalStateException("환불 요청 " + id + "의 상태가 " + status + " (기대: " + expected + ")");
        }
    }

    // 고객 취소 조건 = 반려 조건 (승인 전, 고객 신청, 지연 결제 아님)
    // 규칙은 같지만 이름을 따로 둬서 읽는 사람이 "취소인데 왜 반려 조건?" 하고 헷갈리지 않게 함
    public boolean isCancelable() {
        return isRejectable();
    }

    public void cancel(Instant now) {
        if (!isCancelable()) {
            throw new IllegalStateException("취소할 수 없는 환불 요청: " + id + " " + status);
        }
        this.status = RefundStatus.CANCELED;
        this.updatedAt = now;
    }

    // 제작 불가 판정 철회 가능: 자동 등록·지연 결제 아님·승인 전후 상관없이 PG 시작 전 (BR-REF-06)
    public boolean isWithdrawable() {
        return autoCreated
            && kind != RefundKind.LATE_PAYMENT
            && (status == RefundStatus.REQUESTED || status == RefundStatus.APPROVED)
            && pgStartedAt == null;
    }

    public void withdraw(Instant now) {
        if (!isWithdrawable()) {
            throw new IllegalStateException("철회할 수 없는 환불 요청: " + id + " " + status);
        }
        this.status = RefundStatus.WITHDRAWN;
        this.updatedAt = now;
    }

    // PG 실행을 시작할 수 있는지 (#31 4차): 승인됐고 아직 시작하지 않은 건만. pg_started_at은 처음 한 번만 기록
    public boolean isExecutable() {
        return status == RefundStatus.APPROVED && pgStartedAt == null;
    }

    public void startExecution(Instant now) {
        if (!isExecutable()) {
            throw new IllegalStateException("실행을 시작할 수 없는 환불 요청: " + id + " " + status);
        }
        this.status = RefundStatus.PROCESSING;
        this.pgStartedAt = now;
        this.updatedAt = now;
    }

    // 요청 결과를 아직 정하지 않은 실행 상태 (#69): 진행 중, 또는 불명 항목이 있어 불명
    public boolean isAwaitingResult() {
        return status == RefundStatus.PROCESSING || status == RefundStatus.UNKNOWN;
    }

    // 확정 실패 항목을 다시 보낼 수 있는 요청인지 (#69, API-07-08). 일반 토큰 환불은 새 신청으로 (BR-REF-04)
    public boolean isRetryable() {
        return kind != RefundKind.GENERAL_TOKEN
            && (status == RefundStatus.PARTIAL || status == RefundStatus.FAILED);
    }

    // 재시도 시작: 다시 진행 중으로. PG 실행 시작 시각(pg_started_at)은 처음 값을 그대로 둠
    public void restartExecution(Instant now) {
        if (!isRetryable()) {
            throw new IllegalStateException("재시도할 수 없는 환불 요청: " + id + " " + status);
        }
        this.status = RefundStatus.PROCESSING;
        this.updatedAt = now;
    }

    // PG 결과 반영: 진행 중인 건, 또는 대조로 불명 항목을 확정한 뒤(#69) 불명인 건을 완료·일부 완료·실패·불명으로
    public void finishExecution(RefundStatus result, Instant now) {
        if (result != RefundStatus.COMPLETED && result != RefundStatus.PARTIAL
            && result != RefundStatus.FAILED && result != RefundStatus.UNKNOWN) {
            throw new IllegalArgumentException("실행 결과가 아닌 상태: " + result);
        }
        if (!isAwaitingResult()) {
            throw new IllegalStateException("환불 요청 " + id + "의 상태가 " + status + " (기대: PROCESSING 또는 UNKNOWN)");
        }
        this.status = result;
        this.updatedAt = now;
    }
}
