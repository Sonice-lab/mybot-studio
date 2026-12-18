package com.ragdesk.platform.token.entity;

// 원장 기록 종류 (token_ledger.kind)
public enum TokenLedgerKind {

    BASIC_GRANT,    // 기본 100개 지급 (#28)
    PURCHASE_GRANT, // 충전 지급 (#28)
    RESERVE,        // 예약: 가용 -1, 예약 +1 (#29)
    CONFIRM,        // 확정: 예약 -1 (사용 +1은 묶음에만 기록) (#29)
    RETURN,         // 반환: 예약 -1, 가용 +1 (#29)
    RECOVER,        // 회수: 환불 성공 등으로 안 쓴 토큰을 거둬들임, 가용 -n (#67)
    FORFEIT         // 포기: 탈퇴 시 환불 불가 잔여 토큰 포기 동의 후 소멸, 가용 -n (#70)
}
