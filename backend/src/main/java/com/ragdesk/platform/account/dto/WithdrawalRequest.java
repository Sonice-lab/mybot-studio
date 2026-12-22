package com.ragdesk.platform.account.dto;

import jakarta.validation.constraints.AssertTrue;

// POST /api/v1/me/withdrawal 요청 (API-02-09). 환불 불가 잔여 토큰 포기 동의는 필수 (BR-ACC-02)
// boolean이라 값을 빼고 보내면 false → 400
public record WithdrawalRequest(
    @AssertTrue(message = "남은 토큰 포기에 동의해야 탈퇴할 수 있습니다.") boolean agreeForfeit) {
}
