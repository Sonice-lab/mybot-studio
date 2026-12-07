package com.ragdesk.platform.account.auth;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.ragdesk.platform.global.auth.Role;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

// 로그인·JWT 설정 (docs/security-policy.md 부록 JWT 적용 기준)
// Access Token: HS256 서명, 클레임 iss·sub(회원 ID)·sid(인증 세션)·role·iat·exp
// JWT 내용은 암호화되지 않음(누구나 읽을 수 있음) → 개인정보를 클레임에 넣지 않음
@Configuration
@EnableConfigurationProperties(AuthProperties.class)
public class AuthConfig {

    static final String CLAIM_SID = "sid";
    static final String CLAIM_ROLE = "role";

    private static final OAuth2Error INVALID_CLAIMS =
        new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "Access Token 클레임이 올바르지 않습니다", null);

    // 서버 현재 시각 (UTC). 상세설계 1장 "Clock 주입" — 공통 위치가 정해지면 global로 옮김
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    // AuthProperties가 비밀키 32바이트 이상을 이미 검사함 (HS256은 256비트 이상 키 필요)
    @Bean
    SecretKey jwtSigningKey(AuthProperties properties) {
        return new SecretKeySpec(properties.jwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey jwtSigningKey) {
        return NimbusJwtEncoder.withSecretKey(jwtSigningKey).build();
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey jwtSigningKey, AuthProperties properties, Clock clock) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtSigningKey)
            .macAlgorithm(MacAlgorithm.HS256) // 헤더의 alg를 믿지 않고 HS256만 허용
            .build();
        decoder.setJwtValidator(accessTokenValidator(properties.jwtIssuer(), clock));
        return decoder;
    }

    // 서명이 맞아도 추가로 확인할 것: 만료(오차 허용 0), 발급자, 클레임 형식
    static OAuth2TokenValidator<Jwt> accessTokenValidator(String issuer, Clock clock) {
        JwtTimestampValidator timestamps = new JwtTimestampValidator(Duration.ZERO); // 기본 60초 허용을 끔
        timestamps.setClock(clock);
        return new DelegatingOAuth2TokenValidator<>(
            timestamps,
            new JwtIssuerValidator(issuer),
            AuthConfig::validateClaims);
    }

    private static OAuth2TokenValidatorResult validateClaims(Jwt jwt) {
        boolean valid = jwt.getExpiresAt() != null              // exp가 없으면 영원히 유효해지므로 필수
            && isMemberId(jwt.getSubject())
            && isSessionId(jwt.getClaimAsString(CLAIM_SID))
            && isRole(jwt.getClaimAsString(CLAIM_ROLE));
        return valid ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(INVALID_CLAIMS);
    }

    private static boolean isMemberId(String sub) {
        try {
            return sub != null && Long.parseLong(sub) > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean isSessionId(String sid) {
        if (sid == null) {
            return false;
        }
        try {
            RefreshTokenCodec.decodeSessionId(sid); // 커밋 3: 형식·길이 검사
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean isRole(String role) {
        return Arrays.stream(Role.values()).anyMatch(r -> r.name().equals(role));
    }

}
