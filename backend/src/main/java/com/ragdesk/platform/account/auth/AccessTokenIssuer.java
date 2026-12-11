package com.ragdesk.platform.account.auth;

import java.time.Clock;
import java.time.Instant;

import com.ragdesk.platform.account.auth.TokenLifetime.AccessWindow;
import com.ragdesk.platform.global.auth.Role;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

// Access Token 발급 (로그인 성공, /auth/refresh에서 사용)
// 만료는 30분이되 로그인 절대 만료를 넘지 않음 (TokenLifetime)
// 호출 전에 TokenLifetime.isExpired로 절대 만료를 확인해 401로 처리할 것 (여기서는 IllegalStateException)
@Component
public class AccessTokenIssuer {

    private final JwtEncoder jwtEncoder;
    private final AuthProperties properties;
    private final Clock clock;

    public AccessTokenIssuer(JwtEncoder jwtEncoder, AuthProperties properties, Clock clock) {
        this.jwtEncoder = jwtEncoder;
        this.properties = properties;
        this.clock = clock;
    }

    public IssuedAccessToken issue(long memberId, Role role, byte[] sessionId, Instant absoluteExpiry) {
        AccessWindow window = TokenLifetime.accessWindow(clock.instant(), absoluteExpiry, properties.accessTokenTtl());

        JwtClaimsSet claims = JwtClaimsSet.builder()
            .issuer(properties.jwtIssuer())
            .subject(Long.toString(memberId))
            .issuedAt(window.issuedAt())
            .expiresAt(window.expiresAt())
            .claim(AuthConfig.CLAIM_SID, RefreshTokenCodec.encodeSessionId(sessionId))
            .claim(AuthConfig.CLAIM_ROLE, role.name())
            .build();
        // 알고리즘을 직접 지정: 지정하지 않으면 기본값 RS256(공개키 방식)을 찾다가 실패함
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();

        String token = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedAccessToken(token, window.expiresInSeconds());
    }

    // API-02-10 응답 {accessToken, expiresIn}에 들어갈 값
    public record IssuedAccessToken(String accessToken, long expiresIn) {

        // 로그·디버거에 토큰 원문이 찍히지 않게 (보안 정책: 로그에 인증 토큰 금지)
        @Override
        public String toString() {
            return "IssuedAccessToken[accessToken=***, expiresIn=" + expiresIn + "]";
        }
    }

}
