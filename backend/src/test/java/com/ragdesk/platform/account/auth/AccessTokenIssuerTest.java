package com.ragdesk.platform.account.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import javax.crypto.SecretKey;

import com.ragdesk.platform.account.auth.AccessTokenIssuer.IssuedAccessToken;
import com.ragdesk.platform.global.auth.Role;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

// 발급한 토큰이 커밋 5의 디코더(검증 규칙)를 그대로 통과하는지 = 발급과 검증의 약속이 맞는지
class AccessTokenIssuerTest {

    private static final Instant LOGIN_AT = Instant.parse("2026-12-04T03:00:00Z");
    private static final Instant ABSOLUTE = LOGIN_AT.plus(Duration.ofDays(7));

    private final AuthConfig config = new AuthConfig();
    private final AuthProperties properties = new AuthProperties(
        "test-only-jwt-secret-0123456789abcdef", "ragdesk", Duration.ofMinutes(30), Duration.ofDays(7), true);
    private final SecretKey key = config.jwtSigningKey(properties);
    private final byte[] sessionId = RefreshTokenCodec.newSessionId();

    @Test
    void issuedTokenPassesOurOwnDecoder() {
        IssuedAccessToken issued = issuerAt(LOGIN_AT).issue(42L, Role.ADMIN, sessionId, ABSOLUTE);

        Jwt jwt = decodeAt(LOGIN_AT, issued.accessToken());

        assertThat(jwt.getSubject()).isEqualTo("42");
        assertThat(jwt.getClaimAsString(AuthConfig.CLAIM_ROLE)).isEqualTo("ADMIN");
        assertThat(RefreshTokenCodec.decodeSessionId(jwt.getClaimAsString(AuthConfig.CLAIM_SID))).isEqualTo(sessionId);
        assertThat(jwt.getExpiresAt()).isEqualTo(LOGIN_AT.plus(Duration.ofMinutes(30)));
        assertThat(issued.expiresIn()).isEqualTo(1800);
    }

    @Test
    void nearAbsoluteExpiryTokenIsShorter() {
        Instant tenMinutesBeforeEnd = ABSOLUTE.minus(Duration.ofMinutes(10));

        IssuedAccessToken issued = issuerAt(tenMinutesBeforeEnd).issue(42L, Role.CLIENT, sessionId, ABSOLUTE);

        assertThat(issued.expiresIn()).isEqualTo(600);
        assertThat(decodeAt(tenMinutesBeforeEnd, issued.accessToken()).getExpiresAt()).isEqualTo(ABSOLUTE);
    }

    @Test
    void refusesAfterAbsoluteExpiry() {
        assertThatThrownBy(() -> issuerAt(ABSOLUTE).issue(42L, Role.CLIENT, sessionId, ABSOLUTE))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void toStringHidesToken() {
        IssuedAccessToken issued = issuerAt(LOGIN_AT).issue(42L, Role.CLIENT, sessionId, ABSOLUTE);

        assertThat(issued.toString()).doesNotContain(issued.accessToken()).contains("***");
    }

    private AccessTokenIssuer issuerAt(Instant now) {
        return new AccessTokenIssuer(config.jwtEncoder(key), properties, Clock.fixed(now, ZoneOffset.UTC));
    }

    private Jwt decodeAt(Instant now, String token) {
        return config.jwtDecoder(key, properties, Clock.fixed(now, ZoneOffset.UTC)).decode(token);
    }

}
