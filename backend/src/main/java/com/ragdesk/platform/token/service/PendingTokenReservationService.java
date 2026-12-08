package com.ragdesk.platform.token.service;

import org.springframework.stereotype.Service;

// TokenReservationService 구현 전 임시 빈 — #29 실제 구현으로 교체하며 이 파일은 삭제합니다
// 목적: #49가 main 코드에서 TokenReservationService를 주입해도 애플리케이션이 기동되게 함
// 모든 메서드는 통과시키지 않고 실패합니다 (예약을 임시로 통과시키면 차감 없이 답변이 나가는 구멍이 됨)
// 테스트에서는 이 빈 대신 각자 src/test의 가짜 구현이나 @MockitoBean을 쓰세요
@Service
class PendingTokenReservationService implements TokenReservationService {

    static final String NOT_IMPLEMENTED =
        "TokenReservationService는 아직 구현 전입니다 (#29). 테스트에서는 가짜 구현을 사용하세요.";

    @Override
    public ReserveResult reserve(long botId, String requestKey, long knowledgeVersionId, long settingId) {
        throw new UnsupportedOperationException(NOT_IMPLEMENTED);
    }

    @Override
    public boolean settle(long reservationId, Settlement settlement) {
        throw new UnsupportedOperationException(NOT_IMPLEMENTED);
    }
}
