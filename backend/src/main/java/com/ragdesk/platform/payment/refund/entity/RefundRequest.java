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
// 상태 변경 메서드는 승인·반려·취소·실행 커밋에서 추가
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
}
