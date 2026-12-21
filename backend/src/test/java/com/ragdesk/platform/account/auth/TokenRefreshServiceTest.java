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

import com.ragdesk.platform.account.auth.AccessTokenIssuer.IssuedAccessToken;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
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
    private MemberAuthSession session;

    @BeforeEach
    void setUp() {
        when(sessionRepository.findMemberIdByRefreshTokenHash(any())).thenReturn(Optional.of(MEMBER_ID));
        givenSession(RefreshTokenCodec.hash(REFRESH), expiry);
        givenMember(MemberStatus.ACTIVE);
    }

    @Test
    void issuesAccessTokenAndRotatesRefreshToken() {
        IssuedAccessToken token = new IssuedAccessToken("access", 1800);
        when(issuer.issue(eq(MEMBER_ID), eq(Role.CLIENT), eq(sessionId), eq(expiry))).thenReturn(token);

        RefreshResult result = service.refresh(REFRESH);

        assertThat(result.accessToken()).isEqualTo(token);
        assertThat(result.session().refreshToken()).isNotEqualTo(REFRESH);
        assertThat(result.session().absoluteExpiry()).isEqualTo(expiry); // 회전해도 7일 절대 만료는 그대로
        assertThat(session.hasRefreshTokenHash(RefreshTokenCodec.hash(result.session().refreshToken()))).isTrue();
        assertThat(session.hasRefreshTokenHash(RefreshTokenCodec.hash(REFRESH))).isFalse();
    }

    @Test
    void allowsProfileRequiredMember() {
        givenMember(MemberStatus.PROFILE_REQUIRED);
        when(issuer.issue(anyLong(), any(), any(), any())).thenReturn(new IssuedAccessToken("access", 1800));

        assertThat(service.refresh(REFRESH).accessToken().accessToken()).isEqualTo("access");
    }

    @Test
    void unknownTokenIsUnauthenticated(CapturedOutput output) {
        when(sessionRepository.findMemberIdByRefreshTokenHash(any())).thenReturn(Optional.empty());

        expectUnauthenticated();
        assertThat(output).contains("reason=UNKNOWN_TOKEN");
        assertThat(output).doesNotContain(REFRESH); // 토큰 원문은 남기지 않음
    }

    @Test
    void tokenRotatedByAnotherRequestIsUnauthenticatedAndSessionIsKept(CapturedOutput output) {
        byte[] winnerHash = RefreshTokenCodec.hash("winner-token");
        givenSession(winnerHash, expiry); // 잠금을 기다리는 사이 다른 요청이 먼저 회전한 상태

        expectUnauthenticated();
        assertThat(session.hasRefreshTokenHash(winnerHash)).isTrue(); // 승자 세션은 건드리지 않음
        assertThat(session.getRevokedAt()).isNull();
        assertThat(output).contains("reason=HASH_CHANGED");
    }

    @Test
    void expiredSessionIsUnauthenticated(CapturedOutput output) {
        givenSession(RefreshTokenCodec.hash(REFRESH), NOW);

        expectUnauthenticated();
        verify(issuer, never()).issue(anyLong(), any(), any(), any());
        assertThat(output).contains("reason=SESSION_INACTIVE");
    }

    @Test
    void disabledMemberIsUnauthenticated(CapturedOutput output) {
        givenMember(MemberStatus.DISABLED);

        expectUnauthenticated();
        assertThat(output).contains("reason=MEMBER_BLOCKED");
    }

    @Test
    void lessThanOneSecondLeftIsUnauthenticatedAndDoesNotRotate(CapturedOutput output) {
        when(issuer.issue(anyLong(), any(), any(), any())).thenThrow(new IllegalStateException("too short"));

        expectUnauthenticated();
        assertThat(session.hasRefreshTokenHash(RefreshTokenCodec.hash(REFRESH))).isTrue();
        assertThat(output).contains("reason=NEAR_EXPIRY");
    }

    private void expectUnauthenticated() {
        assertThatThrownBy(() -> service.refresh(REFRESH))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.UNAUTHENTICATED));
    }

    private void givenSession(byte[] refreshTokenHash, Instant expiresAt) {
        session = MemberAuthSession.start(
            MEMBER_ID, sessionId, refreshTokenHash, NOW.minus(Duration.ofHours(1)), expiresAt);
        when(sessionRepository.findByMemberIdForUpdate(MEMBER_ID)).thenReturn(Optional.of(session));
    }

    private void givenMember(MemberStatus status) {
        Member member = mock(Member.class);
        when(member.getId()).thenReturn(MEMBER_ID);
        when(member.getRole()).thenReturn(Role.CLIENT);
        when(member.getStatus()).thenReturn(status);
        when(memberRepository.findByIdForUpdate(MEMBER_ID)).thenReturn(Optional.of(member));
    }

}
