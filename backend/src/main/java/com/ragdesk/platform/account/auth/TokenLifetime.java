package com.ragdesk.platform.account.auth;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

// Access Token 유효 시간 계산 (docs/security-policy.md 부록 JWT 적용 기준)
// - Access Token은 최대 30분, 단 로그인 절대 만료(최초 로그인 + 7일)를 넘지 않음
// - 현재 시각은 매개변수로 받음 (실제 코드는 Clock 빈에서, 테스트는 고정 시각으로)
// - JWT의 iat·exp는 초 단위라서 처음부터 초로 맞춰 계산함
public final class TokenLifetime {

    private TokenLifetime() {
    }

    // 최초 로그인 시각 + 7일. 갱신해도 다시 계산하지 않음 (DB expires_at에 저장)
    public static Instant absoluteExpiry(Instant loginAt, Duration absoluteTtl) {
        return loginAt.plus(absoluteTtl);
    }

    public static boolean isExpired(Instant now, Instant absoluteExpiry) {
        return !now.isBefore(absoluteExpiry);
    }

    // 지금 발급할 Access Token의 발급·만료 시각과 expiresIn(초)
    // 남은 시간이 1초 미만이면 발급할 의미가 없으므로 IllegalStateException (호출 전에 isExpired로 걸러 401 처리)
    public static AccessWindow accessWindow(Instant now, Instant absoluteExpiry, Duration accessTtl) {
        Instant issuedAt = now.truncatedTo(ChronoUnit.SECONDS);
        Instant byTtl = issuedAt.plus(accessTtl);
        Instant capped = byTtl.isBefore(absoluteExpiry) ? byTtl : absoluteExpiry;
        Instant expiresAt = capped.truncatedTo(ChronoUnit.SECONDS); // 버림 → 절대 만료를 넘지 않음

        long expiresIn = Duration.between(now, expiresAt).toSeconds();
        if (expiresIn < 1) {
            throw new IllegalStateException("로그인 유효 기간이 끝났습니다");
        }
        return new AccessWindow(issuedAt, expiresAt, expiresIn);
    }

    // JWT의 iat·exp와 응답의 expiresIn에 그대로 넣는 값
    public record AccessWindow(Instant issuedAt, Instant expiresAt, long expiresInSeconds) {
    }

}
