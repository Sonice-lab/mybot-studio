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

// refund_items — 환불할 결제 1건과 금액 (#31). UK(refund_id, payment_id), UK(execution_key)
// 1차: 제작 결제 1건 전액. 토큰 묶음(lot_id)·수량은 P1 #69라 NULL
@Entity
@Table(name = "refund_items")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RefundItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Column(nullable = false, updatable = false)
    private Long refundId;

    // payment 모듈 소유 → ID로만 참조
    @Column(nullable = false, updatable = false)
    private Long paymentId;

    @Column(updatable = false)
    private Long lotId;

    // KRW 정수 (서버 산정 스냅샷)
    @Column(nullable = false, updatable = false)
    private long amount;

    @Column(updatable = false)
    private Integer quantity;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 32)
    private RefundExecutionStatus status;

    // PG 환불 호출을 구별하는 키 (같은 항목 재실행 방지)
    @Column(nullable = false, updatable = false, length = 128)
    private String executionKey;

    public static RefundItem create(long refundId, long paymentId, long amount, String executionKey, Instant now) {
        RefundItem item = new RefundItem();
        item.refundId = refundId;
        item.paymentId = paymentId;
        item.amount = amount;
        item.status = RefundExecutionStatus.READY;
        item.executionKey = executionKey;
        item.createdAt = now;
        item.updatedAt = now;
        return item;
    }

    // 일반 토큰 환불 (#69): 충전 결제 1건 전액 + 그 결제의 묶음 전체 수량
    public static RefundItem createForLot(long refundId, long paymentId, long lotId, long amount, int quantity,
                                          String executionKey, Instant now) {
        RefundItem item = create(refundId, paymentId, amount, executionKey, now);
        item.lotId = lotId;
        item.quantity = quantity;
        return item;
    }

    // PG 호출 직전 (실행 시작 트랜잭션)
    public void startProcessing(Instant now) {
        if (status != RefundExecutionStatus.READY) {
            throw new IllegalStateException("실행을 시작할 수 없는 환불 항목: " + id + " " + status);
        }
        this.status = RefundExecutionStatus.PROCESSING;
        this.updatedAt = now;
    }

    // PG 결과 반영: 성공·실패·불명
    public void finish(RefundExecutionStatus result, Instant now) {
        if (result == RefundExecutionStatus.READY || result == RefundExecutionStatus.PROCESSING) {
            throw new IllegalArgumentException("실행 결과가 아닌 상태: " + result);
        }
        if (status != RefundExecutionStatus.PROCESSING) {
            throw new IllegalStateException("진행 중이 아닌 환불 항목: " + id + " " + status);
        }
        this.status = result;
        this.updatedAt = now;
    }

    // 확정 실패 항목 재시도 (#69): 다시 PG 호출 직전 상태로. 성공·불명 항목은 거절 (불명은 대조 먼저)
    public void retry(Instant now) {
        if (status != RefundExecutionStatus.FAILED) {
            throw new IllegalStateException("재시도할 수 없는 환불 항목: " + id + " " + status);
        }
        this.status = RefundExecutionStatus.PROCESSING;
        this.updatedAt = now;
    }

    // 대조로 확정할 수 있는 항목 (#69): 불명, 또는 결과 기록 없이 멈춘 진행 중
    public boolean isResolvable() {
        return status == RefundExecutionStatus.UNKNOWN || status == RefundExecutionStatus.PROCESSING;
    }

    // 대조 결과 반영 (#69): PG 조회로 확인한 성공·실패만
    public void resolve(RefundExecutionStatus result, Instant now) {
        if (result != RefundExecutionStatus.SUCCEEDED && result != RefundExecutionStatus.FAILED) {
            throw new IllegalArgumentException("대조 결과가 아닌 상태: " + result);
        }
        if (!isResolvable()) {
            throw new IllegalStateException("대조할 수 없는 환불 항목: " + id + " " + status);
        }
        this.status = result;
        this.updatedAt = now;
    }

}
