package com.ragdesk.platform.token.entity;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// token_wallets — 챗봇당 지갑 1개 (UK bot_id). 1차는 이 잔액 하나로 더하고 뺌 (#28·#29)
// low_notified·zero_notified: 토큰 부족·소진 알림을 이미 보냈는지 (#71, BR-TOK-04)
@Entity
@Table(name = "token_wallets")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TokenWallet {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    // 다른 모듈(chatbot) 엔티티는 연관 대신 ID로 참조 (팀 규칙 4-4)
    @Column(nullable = false, updatable = false)
    private Long botId;

    // 미사용·미예약 수량 (DB CHECK available >= 0)
    @Column(nullable = false)
    private long available;

    // 예약 중 수량 (#29)
    @Column(nullable = false)
    private long reserved;

    // 토큰 부족(10개 이하)·소진(0개) 알림을 이미 보냈는지 (#71). 충전으로 기준을 넘으면 다시 false
    @Column(nullable = false)
    private boolean lowNotified;

    @Column(nullable = false)
    private boolean zeroNotified;

    public static TokenWallet open(long botId, Instant now) {
        TokenWallet wallet = new TokenWallet();
        wallet.botId = botId;
        wallet.createdAt = now;
        wallet.updatedAt = now;
        return wallet;
    }

    // 지급·충전으로 가용 수량 증가
    public void deposit(int quantity, Instant now) {
        if (quantity < 1) {
            throw new IllegalArgumentException("지급 수량은 1 이상이어야 합니다: " + quantity);
        }
        available += quantity;
        updatedAt = now;
    }

    // 예약: 가용 -1, 예약 +1 (#29). 가용이 없으면 서비스가 먼저 걸러야 함
    public void reserveOne(Instant now) {
        if (available < 1) {
            throw new IllegalStateException("가용 토큰이 없습니다: wallet " + id);
        }
        available -= 1;
        reserved += 1;
        updatedAt = now;
    }

    // 확정: 예약 -1 (사용 수량은 묶음에만 기록)
    public void confirmOne(Instant now) {
        requireReserved();
        reserved -= 1;
        updatedAt = now;
    }

    // 반환: 예약 -1, 가용 +1
    public void returnOne(Instant now) {
        requireReserved();
        reserved -= 1;
        available += 1;
        updatedAt = now;

    }

    // 토큰 부족 알림 (#71): 이번에 처음 표시하면 true (이미 보냈으면 false → 다시 보내지 않음)
    public boolean markLowNotified() {
        if (lowNotified) {
            return false;
        }
        lowNotified = true;
        return true;
    }

    public boolean markZeroNotified() {
        if (zeroNotified) {
            return false;
        }
        zeroNotified = true;
        return true;
    }

    // 충전으로 기준을 넘으면 그 기준의 알림을 다시 보낼 수 있게
    public void resetAlerts(long usable, long lowThreshold) {
        if (usable > lowThreshold) {
            lowNotified = false;
        }
        if (usable > 0) {
            zeroNotified = false;
        }
    }

    // #67 회수: 묶음에서 거둬들인 만큼 가용 감소 (묶음 합계와 맞추기)
    public void recover(int quantity, Instant now) {
        if (quantity < 1) {
            throw new IllegalArgumentException("회수 수량은 1 이상이어야 합니다: " + quantity);
        }
        if (available < quantity) {
            throw new IllegalStateException("지갑 가용보다 많이 회수할 수 없습니다: wallet " + id);
        }
        available -= quantity;
        updatedAt = now;
    }

    private void requireReserved() {
        if (reserved < 1) {
            throw new IllegalStateException("예약 중인 토큰이 없습니다: wallet " + id);
        }
    }

}
