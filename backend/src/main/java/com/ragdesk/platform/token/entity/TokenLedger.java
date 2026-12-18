package com.ragdesk.platform.token.entity;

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
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

// token_ledger — 모든 수량 변화의 기록. 수정 금지(@Immutable: INSERT만, UPDATE는 나가지 않음) → updated_at 없음
// 중복 기록 방지: UK event_key (업무별 고정 키, 상세설계 10장)
@Entity
@Immutable
@Table(name = "token_ledger")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TokenLedger {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Long walletId;

    @Column(nullable = false)
    private Long lotId;

    // 예약·확정·반환 기록만 값이 있음 (#29)
    private Long reservationId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 32)
    private TokenLedgerKind kind;

    @Column(nullable = false)
    private int deltaAvailable;

    @Column(nullable = false)
    private int deltaReserved;

    @Column(nullable = false, length = 160)
    private String eventKey;

    // 지급 기록: 가용 +quantity, 예약 변화 없음
    public static TokenLedger grant(long walletId, long lotId, TokenLedgerKind kind, int quantity, String eventKey,
                                    Instant now) {
        TokenLedger ledger = new TokenLedger();
        ledger.walletId = walletId;
        ledger.lotId = lotId;
        ledger.kind = kind;
        ledger.deltaAvailable = quantity;
        ledger.deltaReserved = 0;
        ledger.eventKey = eventKey;
        ledger.createdAt = now;
        return ledger;
    }

    // 예약·확정·반환 기록 (#29). 증감은 종류로 정해짐 (상세설계 10장)
    //   RESERVE: 가용 -1, 예약 +1 / CONFIRM: 예약 -1 / RETURN: 가용 +1, 예약 -1
    public static TokenLedger forReservation(long walletId, long lotId, long reservationId, TokenLedgerKind kind,
                                             Instant now) {
        TokenLedger ledger = new TokenLedger();
        ledger.walletId = walletId;
        ledger.lotId = lotId;
        ledger.reservationId = reservationId;
        ledger.kind = kind;
        switch (kind) {
            case RESERVE -> { ledger.deltaAvailable = -1; ledger.deltaReserved = 1; }
            case CONFIRM -> { ledger.deltaAvailable = 0; ledger.deltaReserved = -1; }
            case RETURN -> { ledger.deltaAvailable = 1; ledger.deltaReserved = -1; }
            default -> throw new IllegalArgumentException("예약 기록 종류가 아닙니다: " + kind);
        }
        // 예약 1건당 종류별 1행 → UK event_key로 이중 기록 방지
        ledger.eventKey = kind.name() + ":reservation:" + reservationId;
        ledger.createdAt = now;
        return ledger;
    }

    // #67 회수 기록: 가용 -quantity, 예약 변화 없음
    public static TokenLedger recover(long walletId, long lotId, int quantity, String eventKey, Instant now) {
        return deduct(walletId, lotId, TokenLedgerKind.RECOVER, quantity, eventKey, now);
    }

    // #70 탈퇴 포기 기록: 가용 -quantity, 예약 변화 없음
    public static TokenLedger forfeit(long walletId, long lotId, int quantity, String eventKey, Instant now) {
        return deduct(walletId, lotId, TokenLedgerKind.FORFEIT, quantity, eventKey, now);
    }

    private static TokenLedger deduct(long walletId, long lotId, TokenLedgerKind kind, int quantity,
                                      String eventKey, Instant now) {
        if (quantity < 1) {
            throw new IllegalArgumentException("차감 수량은 1 이상이어야 합니다: " + quantity);
        }
        TokenLedger ledger = new TokenLedger();
        ledger.walletId = walletId;
        ledger.lotId = lotId;
        ledger.kind = kind;
        ledger.deltaAvailable = -quantity;
        ledger.deltaReserved = 0;
        ledger.eventKey = eventKey;
        ledger.createdAt = now;
        return ledger;
    }

}
