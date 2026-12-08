package com.ragdesk.platform.token.entity;

// 원장 기록 종류 (token_ledger.kind) — #29에서 예약·확정·반환·만료 회수를 추가
public enum TokenLedgerKind {

    BASIC_GRANT,    // 기본 100개 지급
    PURCHASE_GRANT  // 충전 지급

}
