package com.ragdesk.platform.token.repository;

import com.ragdesk.platform.token.entity.TokenLotKind;

// 묶음 종류·환불 잠금 여부별 가용 합계 (TokenLotRepository.sumAvailableByKind 결과 한 줄)
// JPQL sum()은 Long, boolean 컬럼은 Boolean으로 넘어오므로 래퍼 타입 사용
public record LotBalance(TokenLotKind kind, Boolean refundLocked, Long available) {}
