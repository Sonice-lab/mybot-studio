package com.ragdesk.platform.account.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import javax.crypto.SecretKey;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;

// 스프링 컨텍스트 없이 설정 클래스의 메서드를 직접 불러 검증 규칙만 확인
class AuthConfigJwtTest {

    private static final String ISSUER = "ragdesk";
    private static final Instant NOW = Instant.parse("2026-12-04T03:00:00Z");

    private final AuthConfig config = new AuthConfig();
    private final AuthProperties properties = properties("test-only-jwt-secret-0123456789abcdef");
    private final SecretKey key = config.jwtSigningKey(properties);

    @Test
    void validTokenPasses() {
        Jwt jwt = decoderAt(NOW.plusSeconds(60)).decode(sign(key, validClaims().build()));

        assertThat(jwt.getSubject()).isEqualTo("42");
        assertThat(jwt.getClaimAsString(AuthConfig.CLAIM_ROLE)).isEqualTo("CLIENT");
    }

    @Test
    void expiredTokenIsRejectedWithoutGracePeriod() {
        String token = sign(key, validClaims().build());

        // 스프링 기본값이면 60초 봐주지만 오차 허용을 0으로 했으므로 1초만 지나도 거절
        assertThatThrownBy(() -> decoderAt(NOW.plusSeconds(1801)).decode(token))
            .isInstanceOf(JwtException.class);
    }

    @Test
    void tamperedSignatureIsRejected() {
        String token = sign(key, validClaims().build());
        int i = token.lastIndexOf('.') + 5; // 서명 부분의 한 글자
        char flipped = token.charAt(i) == 'A' ? 'B' : 'A';
        String tampered = token.substring(0, i) + flipped + token.substring(i + 1);

        assertThatThrownBy(() -> decoderAt(NOW).decode(tampered)).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenSignedWithAnotherKeyIsRejected() {
        SecretKey otherKey = config.jwtSigningKey(properties("another-secret-for-attacker-0123456789"));

        assertThatThrownBy(() -> decoderAt(NOW).decode(sign(otherKey, validClaims().build())))
            .isInstanceOf(JwtException.class);
    }

    @Test
    void wrongIssuerIsRejected() {
        String token = sign(key, validClaims().issuer("someone-else").build());

        assertThatThrownBy(() -> decoderAt(NOW).decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void malformedClaimsAreRejected() {
        JwtDecoder decoder = decoderAt(NOW);

        String noSid = sign(key, validClaims().claims(c -> c.remove(AuthConfig.CLAIM_SID)).build());
        String badRole = sign(key, validClaims().claim(AuthConfig.CLAIM_ROLE, "OPERATOR").build());
        String badSub = sign(key, validClaims().subject("abc").build());

        assertThatThrownBy(() -> decoder.decode(noSid)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(badRole)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(badSub)).isInstanceOf(JwtException.class);
    }

    private JwtDecoder decoderAt(Instant now) {
        return config.jwtDecoder(key, properties, Clock.fixed(now, ZoneOffset.UTC));
    }

    private String sign(SecretKey signingKey, JwtClaimsSet claims) {
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return config.jwtEncoder(signingKey).encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private static JwtClaimsSet.Builder validClaims() {
        return JwtClaimsSet.builder()
            .issuer(ISSUER)
            .subject("42")
            .issuedAt(NOW)
            .expiresAt(NOW.plusSeconds(1800))
            .claim(AuthConfig.CLAIM_SID, RefreshTokenCodec.encodeSessionId(RefreshTokenCodec.newSessionId()))
            .claim(AuthConfig.CLAIM_ROLE, "CLIENT");
    }

    private static AuthProperties properties(String secret) {
        return new AuthProperties(secret, ISSUER, Duration.ofMinutes(30), Duration.ofDays(7), true);
    }

}
