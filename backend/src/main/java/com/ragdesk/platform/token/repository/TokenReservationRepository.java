package com.ragdesk.platform.token.repository;

import java.util.Optional;

import com.ragdesk.platform.token.entity.TokenReservation;

import org.springframework.data.jpa.repository.JpaRepository;

// 잠금 조회(정산용)는 settle 구현 커밋에서 추가
public interface TokenReservationRepository extends JpaRepository<TokenReservation, Long> {

    // 같은 질문의 예약이 이미 있는지 (UK bot_id + request_key)
    Optional<TokenReservation> findByBotIdAndRequestKey(long botId, String requestKey);
}
