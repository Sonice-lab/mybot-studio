package com.ragdesk.platform.account.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import com.ragdesk.platform.account.entity.MemberAuthSession;
import com.ragdesk.platform.account.repository.MemberAuthSessionRepository;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

class AccessTokenAuthenticatorTest {

    private static final Instant NOW = Instant.parse("2026-12-07T03:00:00Z");
    private static final long MEMBER_ID = 1L;

    private final MemberAuthSessionRepository repository = mock(MemberAuthSessionRepository.class);
    private AccessTokenAuthenticator authenticator;
    private byte[] sessionId;

    @BeforeEach
    void setUp() {
        authenticator = new AccessTokenAuthenticator(repository, Clock.fixed(NOW, ZoneOffset.UTC));
        sessionId = RefreshTokenCodec.newSessionId();
    }

    @Test
    void currentSessionBecomesLoginUser() {
        givenSession(sessionId, NOW.plus(Duration.ofDays(7)));

        UsernamePasswordAuthenticationToken result = authenticator.authenticate(jwt(sessionId, Role.CLIENT));

        assertThat(result.isAuthenticated()).isTrue();
        assertThat(result.getPrincipal()).isEqualTo(new LoginUser(MEMBER_ID, Role.CLIENT));
        assertThat(result.getAuthorities()).extracting(GrantedAuthority::getAuthority)
            .containsExactly("ROLE_CLIENT");
    }

    @Test
    void rejectsWhenNoSessionExists() {
        when(repository.findById(MEMBER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authenticator.authenticate(jwt(sessionId, Role.CLIENT)))
            .isInstanceOf(InvalidBearerTokenException.class);
    }

    @Test
    void rejectsTokenFromReplacedSession() {
        // 다른 곳에서 다시 로그인 → DB의 sid가 바뀜 → 예전 토큰의 sid는 불일치
        givenSession(RefreshTokenCodec.newSessionId(), NOW.plus(Duration.ofDays(7)));

        assertThatThrownBy(() -> authenticator.authenticate(jwt(sessionId, Role.CLIENT)))
            .isInstanceOf(InvalidBearerTokenException.class);
    }

    @Test
    void rejectsWhenSessionExpired() {
        givenSession(sessionId, NOW); // 만료 시각 == 지금 → 만료로 봄

        assertThatThrownBy(() -> authenticator.authenticate(jwt(sessionId, Role.CLIENT)))
            .isInstanceOf(InvalidBearerTokenException.class);
    }

    private void givenSession(byte[] sid, Instant expiresAt) {
        MemberAuthSession session = MemberAuthSession.start(
            MEMBER_ID, sid, new byte[32], NOW.minus(Duration.ofHours(1)), expiresAt);
        when(repository.findById(MEMBER_ID)).thenReturn(Optional.of(session));
    }

    private Jwt jwt(byte[] sid, Role role) {
        return Jwt.withTokenValue("test-token")
            .header("alg", "HS256")
            .subject(String.valueOf(MEMBER_ID))
            .claim(AuthConfig.CLAIM_SID, RefreshTokenCodec.encodeSessionId(sid))
            .claim(AuthConfig.CLAIM_ROLE, role.name())
            .issuedAt(NOW.minusSeconds(60))
            .expiresAt(NOW.plusSeconds(1740))
            .build();
    }

}
