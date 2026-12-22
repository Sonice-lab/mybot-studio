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

// refund_attempts — PG 환불 호출 1회 (#31). UK(item_id, attempt), UK(pg_cancel_id)
// 호출 전에 PROCESSING으로 먼저 기록하고, 결과를 받으면 갱신 (상세설계 11장)
@Entity
@Table(name = "refund_attempts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RefundAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Column(nullable = false, updatable = false)
    private Long itemId;

    // 같은 항목의 몇 번째 시도인지 (1부터). 1차는 1회만
    @Column(nullable = false, updatable = false)
    private int attempt;

    @Column(length = 128)
    private String pgCancelId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 32)
    private RefundExecutionStatus status;

    @Column(length = 64)
    private String errorCode;

    private Instant completedAt;

    public static RefundAttempt start(long itemId, int attempt, Instant now) {
        RefundAttempt row = new RefundAttempt();
        row.itemId = itemId;
        row.attempt = attempt;
        row.status = RefundExecutionStatus.PROCESSING;
        row.createdAt = now;
        row.updatedAt = now;
        return row;
    }

    // PG 결과 반영. 불명(UNKNOWN)은 아직 끝난 게 아니므로 완료 시각을 비워 둠 (대조는 P1 #69)
    public void finish(RefundExecutionStatus result, String errorCode, Instant now) {
        if (result == RefundExecutionStatus.READY || result == RefundExecutionStatus.PROCESSING) {
            throw new IllegalArgumentException("실행 결과가 아닌 상태: " + result);
        }
        if (status != RefundExecutionStatus.PROCESSING) {
            throw new IllegalStateException("진행 중이 아닌 환불 시도: " + id + " " + status);
        }
        this.status = result;
        this.errorCode = errorCode;
        this.completedAt = result == RefundExecutionStatus.UNKNOWN ? null : now;
        this.updatedAt = now;
    }

    // 대조 결과 반영 (#69): 불명이거나 결과 없이 멈춘 시도를 성공·실패로 확정하고 완료 시각 기록
    public void resolve(RefundExecutionStatus result, String errorCode, Instant now) {
        if (result != RefundExecutionStatus.SUCCEEDED && result != RefundExecutionStatus.FAILED) {
            throw new IllegalArgumentException("대조 결과가 아닌 상태: " + result);
        }
        if (status != RefundExecutionStatus.UNKNOWN && status != RefundExecutionStatus.PROCESSING) {
            throw new IllegalStateException("대조할 수 없는 환불 시도: " + id + " " + status);
        }
        this.status = result;
        this.errorCode = errorCode;
        this.completedAt = now;
        this.updatedAt = now;
    }

}
