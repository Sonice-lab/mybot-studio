package com.ragdesk.platform.token.entity;

import java.time.Duration;
import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

// token_reservations — 질문 1건 = 예약 1행 (#29). 중복 방지: UK(bot_id, request_key)
// 상태는 RESERVED에서 한 번만 CONFIRMED 또는 RETURNED로 바뀜 (다시 바뀌지 않음)
// 지식 버전·설정 ID는 예약 시점 값을 고정 (답변 중 설정이 바뀌어도 이 값 사용, ERD 7.3)
@Entity
@Table(name = "token_reservations")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TokenReservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Column(nullable = false, updatable = false)
    private Long lotId;

    // 다른 모듈(chatbot·knowledge) 엔티티는 연관 대신 ID로 참조 (팀 규칙 4-4)
    @Column(nullable = false, updatable = false)
    private Long botId;

    @Column(nullable = false, updatable = false, length = 64)
    private String requestKey;

    @Column(nullable = false, updatable = false)
    private Long knowledgeVersionId;

    @Column(nullable = false, updatable = false)
    private Long settingId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private TokenReservationStatus status;

    @Column(nullable = false, updatable = false)
    private Instant expiresAt;

    private Instant settledAt;

    public static TokenReservation reserve(long lotId, long botId, String requestKey, long knowledgeVersionId,
                                           long settingId, Instant now, Duration ttl) {
        TokenReservation reservation = new TokenReservation();
        reservation.lotId = lotId;
        reservation.botId = botId;
        reservation.requestKey = requestKey;
        reservation.knowledgeVersionId = knowledgeVersionId;
        reservation.settingId = settingId;
        reservation.status = TokenReservationStatus.RESERVED;
        reservation.expiresAt = now.plus(ttl);
        reservation.createdAt = now;
        reservation.updatedAt = now;
        return reservation;
    }

    public boolean isReserved() {
        return status == TokenReservationStatus.RESERVED;
    }

    // 정상 답변 → 확정
    public void confirm(Instant now) {
        settle(TokenReservationStatus.CONFIRMED, now);
    }

    // 실패·시간 초과·만료 → 반환
    public void returnToWallet(Instant now) {
        settle(TokenReservationStatus.RETURNED, now);
    }

    private void settle(TokenReservationStatus result, Instant now) {
        if (!isReserved()) {
            // 서비스가 isReserved()로 먼저 걸러야 함. 여기까지 오면 호출 순서 버그
            throw new IllegalStateException("예약 중이 아닌 예약은 정산할 수 없습니다: " + id + " " + status);
        }
        status = result;
        settledAt = now;
        updatedAt = now;
    }

}
