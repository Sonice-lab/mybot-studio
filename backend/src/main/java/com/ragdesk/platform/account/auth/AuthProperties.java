package com.ragdesk.platform.account.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

@ConfigurationProperties("app.auth")
public record AuthProperties(
    String jwtSecret,          // yml의 jwt-secret → 자동으로 jwtSecret에 연결
    String jwtIssuer,
    Duration accessTokenTtl,   // "30m" → Duration.ofMinutes(30)
    Duration refreshAbsoluteTtl,
    boolean cookieSecure) {

    static final int MIN_SECRET_BYTES = 32;

    // compact 생성자: 값이 채워지는 순간 검사 → 잘못되면 서버 시작 실패
    public AuthProperties {
        if (jwtSecret == null || jwtSecret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("JWT_SECRET 이 없거나 32바이트보다 짧습니다. 예: openssl rand -base64 32");
        }
        if (jwtIssuer == null || jwtIssuer.isBlank()) {
            throw new IllegalStateException("app.auth.jwt-issuer 가 비어 있습니다.");
        }
        requirePositive(accessTokenTtl, "app.auth.access-token-ttl");
        requirePositive(refreshAbsoluteTtl, "app.auth.refresh-absolute-ttl");
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalStateException(name + " 는 0보다 커야 합니다.");
        }
    }

    // 로그·예외 메시지에 비밀값이 찍히지 않게
    @Override
    public String toString() {
        return "AuthProperties[jwtIssuer=" + jwtIssuer + ", accessTokenTtl=" + accessTokenTtl
            + ", refreshAbsoluteTtl=" + refreshAbsoluteTtl + ", cookieSecure=" + cookieSecure + ", jwtSecret=****]";
    }
}



