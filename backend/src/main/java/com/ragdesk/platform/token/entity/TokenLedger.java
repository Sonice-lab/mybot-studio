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

}
