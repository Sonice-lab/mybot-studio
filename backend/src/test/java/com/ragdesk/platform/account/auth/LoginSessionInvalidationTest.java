package com.ragdesk.platform.account.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.repository.MemberAuthSessionRepository;
import com.ragdesk.platform.account.repository.MemberRepository;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

// #66 로그아웃 폐기와 세션 무효화 이벤트를 진짜 MySQL로 확인
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@RecordApplicationEvents
class LoginSessionInvalidationTest {

    @Autowired LoginSessionService loginSessionService;
    @Autowired TokenRefreshService refreshService;
    @Autowired MemberRepository memberRepository;
    @Autowired MemberAuthSessionRepository sessionRepository;
    @Autowired ApplicationEvents events;

    private Long memberId;

    @BeforeEach
    void setUp() {
        memberId = memberRepository.save(Member.newClient(
                "https://accounts.google.com", "session-invalidation-sub", "invalidation@example.com", Instant.now()))
            .getId();
    }

    @AfterEach
    void tearDown() {
        sessionRepository.deleteById(memberId);
        memberRepository.deleteById(memberId);
    }

    @Test
    void firstLoginPublishesNothing() {
        loginSessionService.start(memberId);

        assertThat(events.stream(LoginSessionInvalidatedEvent.class)).isEmpty();
    }

    @Test
    void reloginPublishesPreviousSid() {
        loginSessionService.start(memberId);
        String previousSid = currentSid();

        loginSessionService.start(memberId);

        assertThat(events.stream(LoginSessionInvalidatedEvent.class))
            .containsExactly(new LoginSessionInvalidatedEvent(memberId, previousSid));
        assertThat(currentSid()).isNotEqualTo(previousSid);
    }

    @Test
    void logoutRevokesSessionPublishesSidAndRefreshFails() {
        String token = loginSessionService.start(memberId).refreshToken();
        String sid = currentSid();

        loginSessionService.logout(token);

        assertThat(sessionRepository.findById(memberId).orElseThrow().getRevokedAt()).isNotNull();
        assertThat(events.stream(LoginSessionInvalidatedEvent.class))
            .containsExactly(new LoginSessionInvalidatedEvent(memberId, sid));
        expectUnauthenticated(token);
    }

    @Test
    void logoutWithRotatedOldTokenDoesNothing() {
        String oldToken = loginSessionService.start(memberId).refreshToken();
        String newToken = refreshService.refresh(oldToken).session().refreshToken();

        loginSessionService.logout(oldToken);

        assertThat(sessionRepository.findById(memberId).orElseThrow().getRevokedAt()).isNull();
        assertThat(events.stream(LoginSessionInvalidatedEvent.class)).isEmpty();
        assertThat(refreshService.refresh(newToken).accessToken().accessToken()).isNotBlank();
    }

    @Test
    void reloginAfterLogoutWorksAndPublishesNothingMore() {
        String token = loginSessionService.start(memberId).refreshToken();
        loginSessionService.logout(token);
        events.clear();

        String again = loginSessionService.start(memberId).refreshToken();

        assertThat(events.stream(LoginSessionInvalidatedEvent.class)).isEmpty(); // 이미 폐기된 세션은 알리지 않음
        assertThat(refreshService.refresh(again).accessToken().accessToken()).isNotBlank();
    }

    private String currentSid() {
        return RefreshTokenCodec.encodeSessionId(sessionRepository.findById(memberId).orElseThrow().getSessionId());
    }

    private void expectUnauthenticated(String token) {
        assertThatThrownBy(() -> refreshService.refresh(token))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.UNAUTHENTICATED));
    }

}
