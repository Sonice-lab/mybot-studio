package com.ragdesk.platform.token.entity;

// 예약 상태 (token_reservations.status, ERD 상태 코드표 "예약")
public enum TokenReservationStatus {

    RESERVED,  // 예약 중 (AI 답변 대기)
    CONFIRMED, // 정상 답변 → 1개 사용
    RETURNED   // 실패·시간 초과·만료 → 지갑으로 반환

}
