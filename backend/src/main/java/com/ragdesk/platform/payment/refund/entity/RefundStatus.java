package com.ragdesk.platform.payment.refund.entity;

// refund_requests.status (ERD 5장 "환불 신청"). DB에 생길 수 있는 값은 모두 둠 (P1 값 포함)
// 1차 흐름: REQUESTED → APPROVED → PROCESSING → COMPLETED / FAILED, 또는 REJECTED·CANCELED
public enum RefundStatus {
    REQUESTED,
    APPROVED,
    PROCESSING,
    UNKNOWN,     // P1 #69: PG 결과 불명확
    PARTIAL,     // P1 #69: 일부 항목만 성공
    FAILED,
    COMPLETED,
    REJECTED,
    CANCELED,
    WITHDRAWN    // P1 #69: 제작 불가 판정 철회
}
