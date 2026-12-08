package com.ragdesk.platform.token.repository;

import java.util.Optional;

import com.ragdesk.platform.token.entity.TokenReservation;
import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TokenReservationRepository extends JpaRepository<TokenReservation, Long> {

    // 같은 질문의 예약이 이미 있는지 (UK bot_id + request_key)
    Optional<TokenReservation> findByBotIdAndRequestKey(long botId, String requestKey);

    // 정산 직전 잠금 (잠금 순서의 마지막: 챗봇 → 지갑 → 묶음 → 예약)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from TokenReservation r where r.id = :id")
    Optional<TokenReservation> findByIdForUpdate(@Param("id") long id);
}
