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
// 사용 순서: 기본 먼저·유료는 오래된 것부터, 환불 잠금 묶음 제외 (TokenLotRepository.findUsableForUpdate, #67)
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

    // 환불 잠금 (#67 TokenLotRefundService로 잠금·해제, 실제 호출은 환불 확장 #69). 잠긴 묶음은 예약에 쓰지 않음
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

    // 예약: 가용 -1, 예약 +1 (#29)
    public void reserveOne(Instant now) {
        if (available < 1) {
            throw new IllegalStateException("가용 토큰이 없는 묶음입니다: lot " + id);
        }
        available -= 1;
        reserved += 1;
        updatedAt = now;
    }

    // 확정: 예약 -1, 사용 +1
    public void confirmOne(Instant now) {
        requireReserved();
        reserved -= 1;
        used += 1;
        updatedAt = now;
    }

    // 반환: 예약 -1, 가용 +1
    public void returnOne(Instant now) {
        requireReserved();
        reserved -= 1;
        available += 1;
        updatedAt = now;
    }

    // #67 환불 잠금: 환불 처리 중에는 예약에 쓰지 않음. 수량은 그대로 (지갑 available에도 포함된 채로)
    // 이미 잠겨 있으면 아무것도 안 함 → 환불 재시도에도 안전
    public void lockForRefund(Instant now) {
        if (!refundLocked) {
            refundLocked = true;
            updatedAt = now;
        }
    }

    // #67 환불 반려·취소 시 해제 → 다시 예약에 쓰임
    public void unlockForRefund(Instant now) {
        if (refundLocked) {
            refundLocked = false;
            updatedAt = now;
        }
    }

    // #67 회수: 남은 가용 수량을 모두 recovered로 옮기고 그 수량을 돌려줌 (예약 중인 수량은 그대로)
    // 남은 게 없으면 0 → 두 번 불러도 안전
    public int recoverAvailable(Instant now) {
        int quantity = available;
        if (quantity == 0) {
            return 0;
        }
        available = 0;
        recovered += quantity;
        updatedAt = now;
        return quantity;
    }

    private void requireReserved() {
        if (reserved < 1) {
            throw new IllegalStateException("예약 중인 토큰이 없는 묶음입니다: lot " + id);
        }
    }

}
