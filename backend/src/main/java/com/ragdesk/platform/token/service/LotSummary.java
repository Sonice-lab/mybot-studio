package com.ragdesk.platform.token.service;

import com.ragdesk.platform.token.entity.TokenLotKind;

// 묶음 한 개의 수량 요약 (#70 탈퇴 조건 확인). 엔티티가 아니라 값만 → 1차 캐시와 무관하게 조회 시점 DB 값
// JPQL 생성자 표현식으로 만들어서 래퍼 타입 사용. paymentId는 기본 묶음이면 null
public record LotSummary(Long botId, Long lotId, TokenLotKind kind, Long paymentId, Integer initialQty,
                         Integer available, Integer reserved, Integer used, Boolean refundLocked) {

    // 한 개도 쓰지 않았고 예약도 없고 환불 잠금도 없는 유료 묶음 = 일반 토큰 환불 가능 (BR-REF-01)
    public boolean isRefundableCharge() {
        return kind == TokenLotKind.PAID && !refundLocked && used == 0 && reserved == 0
            && available.equals(initialQty) && available > 0;
    }
}
