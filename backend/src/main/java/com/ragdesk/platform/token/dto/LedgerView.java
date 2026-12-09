package com.ragdesk.platform.token.dto;

import com.ragdesk.platform.token.entity.TokenLedger;
import com.ragdesk.platform.token.entity.TokenLedgerKind;

import java.time.Instant;

// API-06-10 목록 항목 (API 명세 14장 LedgerView). BIGINT ID는 문자열 (conventions 6장)
// quantity: 이 기록으로 움직인 토큰 수 (지급 = 지급 수, 예약·확정·반환 = 1). 무슨 일인지는 type으로 구분
public record LedgerView(String id, TokenLedgerKind type, int quantity, String lotId, Instant createdAt) {

    public static LedgerView from(TokenLedger ledger) {
        int quantity = Math.max(Math.abs(ledger.getDeltaAvailable()), Math.abs(ledger.getDeltaReserved()));
        return new LedgerView(
            String.valueOf(ledger.getId()),
            ledger.getKind(),
            quantity,
            String.valueOf(ledger.getLotId()),
            ledger.getCreatedAt());
    }
}
