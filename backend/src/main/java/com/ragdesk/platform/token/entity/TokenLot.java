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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

// token_lots — 지급 1건 = 묶음 1행. 중복 지급 방지: UK grant_key, UK payment_id
// 수량 보존식: initialQty = available + reserved + used + recovered (상세설계 10장)
// 1차는 지급 시 기록만, 사용 순서(기본 먼저·유료 오래된 것부터)·환불 잠금·잔여 계산은 P1 #67
@Entity
@Table(name = "token_lots")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TokenLot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Column(nullable = false, updatable = false)
    private Long walletId;

    // 충전 묶음만 값이 있음 (payment 모듈의 결제 ID, 기본 지급은 null)
    @Column(updatable = false)
    private Long paymentId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, updatable = false, length = 16)
    private TokenLotKind kind;

    @Column(nullable = false, updatable = false)
    private int initialQty;

    @Column(nullable = false)
    private int available;

    @Column(nullable = false)
    private int reserved;

    @Column(nullable = false)
    private int used;

    @Column(nullable = false)
    private int recovered;

    // 환불 잠금 (P1 #67·#69), 1차는 항상 false
    @Column(nullable = false)
    private boolean refundLocked;

    @Column(nullable = false, updatable = false, length = 100)
    private String grantKey;

    public static TokenLot basic(long walletId, int quantity, String grantKey, Instant now) {
        return new TokenLot(walletId, null, TokenLotKind.BASIC, quantity, grantKey, now);
    }

    public static TokenLot purchased(long walletId, long paymentId, int quantity, String grantKey, Instant now) {
        return new TokenLot(walletId, paymentId, TokenLotKind.PAID, quantity, grantKey, now);
    }

    private TokenLot(long walletId, Long paymentId, TokenLotKind kind, int quantity, String grantKey,
                     Instant now) {
        if (quantity < 1) {
            throw new IllegalArgumentException("묶음 수량은 1 이상이어야 합니다: " + quantity);
        }
        this.walletId = walletId;
        this.paymentId = paymentId;
        this.kind = kind;
        this.initialQty = quantity;
        this.available = quantity;
        this.grantKey = grantKey;
        this.createdAt = now;
        this.updatedAt = now;
    }

}
