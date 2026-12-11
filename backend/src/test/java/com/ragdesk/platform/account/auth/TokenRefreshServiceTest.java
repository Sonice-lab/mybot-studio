package com.ragdesk.platform.account.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.MemberAuthSession;
import com.ragdesk.platform.account.entity.MemberStatus;
import com.ragdesk.platform.account.repository.MemberAuthSessionRepository;
import com.ragdesk.platform.account.repository.MemberRepository;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.ragdesk.platform.account.auth.AccessTokenIssuer.IssuedAccessToken;

class TokenRefreshServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-07T03:00:00Z");
    private static final long MEMBER_ID = 1L;
    private static final String REFRESH = "refresh-token";

    private final MemberAuthSessionRepository sessionRepository = mock(MemberAuthSessionRepository.class);
    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final AccessTokenIssuer issuer = mock(AccessTokenIssuer.class);
    private final TokenRefreshService service = new TokenRefreshService(
        sessionRepository, memberRepository, issuer, Clock.fixed(NOW, ZoneOffset.UTC));

    private final byte[] sessionId = RefreshTokenCodec.newSessionId();
    private final Instant expiry = NOW.plus(Duration.ofDays(7));

    @BeforeEach
    void setUp() {
        givenSession(expiry);
        givenMember(MemberStatus.ACTIVE);
    }

    @Test
    void issuesAccessTokenForSameSessionWithRoleFromDb() {
        IssuedAccessToken token = new IssuedAccessToken("access", 1800);
        when(issuer.issue(eq(MEMBER_ID), eq(Role.CLIENT), eq(sessionId), eq(expiry))).thenReturn(token);

        assertThat(service.refresh(REFRESH)).isEqualTo(token);
    }

    @Test
    void allowsProfileRequiredMember() {
        givenMember(MemberStatus.PROFILE_REQUIRED);
        when(issuer.issue(anyLong(), any(), any(), any())).thenReturn(new IssuedAccessToken("access", 1800));

        assertThat(service.refresh(REFRESH).accessToken()).isEqualTo("access");
    }

    @Test
    void unknownTokenIsUnauthenticated() {
        when(sessionRepository.findByRefreshTokenHash(any())).thenReturn(Optional.empty());

        expectUnauthenticated();
    }

    @Test
    void expiredSessionIsUnauthenticated() {
        givenSession(NOW);

        expectUnauthenticated();
        verify(issuer, never()).issue(anyLong(), any(), any(), any());
    }

    @Test
    void disabledMemberIsUnauthenticated() {
        givenMember(MemberStatus.DISABLED);

        expectUnauthenticated();
    }

    @Test
    void lessThanOneSecondLeftIsUnauthenticatedNot500() {
        when(issuer.issue(anyLong(), any(), any(), any())).thenThrow(new IllegalStateException("too short"));

        expectUnauthenticated();
    }

    private void expectUnauthenticated() {
        assertThatThrownBy(() -> service.refresh(REFRESH))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.UNAUTHENTICATED));
    }

    private void givenSession(Instant expiresAt) {
        MemberAuthSession session = MemberAuthSession.start(
            MEMBER_ID, sessionId, RefreshTokenCodec.hash(REFRESH), NOW.minus(Duration.ofHours(1)), expiresAt);
        when(sessionRepository.findByRefreshTokenHash(any())).thenReturn(Optional.of(session));
    }

    private void givenMember(MemberStatus status) {
        Member member = mock(Member.class);
        when(member.getId()).thenReturn(MEMBER_ID);
        when(member.getRole()).thenReturn(Role.CLIENT);
        when(member.getStatus()).thenReturn(status);
        when(memberRepository.findById(MEMBER_ID)).thenReturn(Optional.of(member));
    }

}
