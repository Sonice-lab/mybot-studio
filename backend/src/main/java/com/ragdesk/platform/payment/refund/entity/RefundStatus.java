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
    WITHDRAWN;   // P1 #69: 제작 불가 판정 철회

    // 이 상태면 챗봇 환불 차단을 유지할 필요가 없음 (끝났지만 챗봇은 그대로 운영)
    public boolean releasesBlock() {
        return this == REJECTED || this == CANCELED || this == WITHDRAWN;
    }
}
