package com.ragdesk.platform.account.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;

import com.ragdesk.platform.account.auth.TokenLifetime.AccessWindow;
import org.junit.jupiter.api.Test;

class TokenLifetimeTest {

    private static final Duration ACCESS_TTL = Duration.ofMinutes(30);
    private static final Duration ABSOLUTE_TTL = Duration.ofDays(7);
    private static final Instant LOGIN_AT = Instant.parse("2026-12-04T03:00:00Z");
    private static final Instant ABSOLUTE = TokenLifetime.absoluteExpiry(LOGIN_AT, ABSOLUTE_TTL);

    @Test
    void absoluteExpiryIsSevenDaysFromLogin() {
        assertThat(ABSOLUTE).isEqualTo(Instant.parse("2026-12-11T03:00:00Z"));
    }

    @Test
    void normallyThirtyMinutes() {
        AccessWindow window = TokenLifetime.accessWindow(LOGIN_AT, ABSOLUTE, ACCESS_TTL);

        assertThat(window.expiresInSeconds()).isEqualTo(1800);
        assertThat(window.expiresAt()).isEqualTo(Instant.parse("2026-12-04T03:30:00Z"));
    }

    @Test
    void cappedByAbsoluteExpiryNearTheEnd() {
        Instant tenMinutesBeforeEnd = ABSOLUTE.minus(Duration.ofMinutes(10));

        AccessWindow window = TokenLifetime.accessWindow(tenMinutesBeforeEnd, ABSOLUTE, ACCESS_TTL);

        assertThat(window.expiresInSeconds()).isEqualTo(600); // 30분이 아니라 10분
        assertThat(window.expiresAt()).isEqualTo(ABSOLUTE);   // 절대 만료를 넘지 않음
    }

    @Test
    void timesAreWholeSecondsForJwt() {
        Instant withMillis = Instant.parse("2026-12-04T03:00:00.700Z");

        AccessWindow window = TokenLifetime.accessWindow(withMillis, ABSOLUTE, ACCESS_TTL);

        assertThat(window.issuedAt()).isEqualTo(Instant.parse("2026-12-04T03:00:00Z"));
        assertThat(window.expiresAt().getNano()).isZero();
    }

    @Test
    void neverPassesAbsoluteExpiryWithFraction() {
        Instant absoluteWithFraction = Instant.parse("2026-12-11T03:00:00.700Z");
        Instant fiveMinutesBefore = Instant.parse("2026-12-11T02:55:00Z");

        AccessWindow window = TokenLifetime.accessWindow(fiveMinutesBefore, absoluteWithFraction, ACCESS_TTL);

        assertThat(window.expiresAt()).isEqualTo(Instant.parse("2026-12-11T03:00:00Z")); // 버림
        assertThat(window.expiresInSeconds()).isEqualTo(300);
    }

    @Test
    void expiredAtOrAfterAbsoluteExpiry() {
        assertThat(TokenLifetime.isExpired(ABSOLUTE.minusSeconds(1), ABSOLUTE)).isFalse();
        assertThat(TokenLifetime.isExpired(ABSOLUTE, ABSOLUTE)).isTrue(); // 정각도 만료
        assertThat(TokenLifetime.isExpired(ABSOLUTE.plusSeconds(1), ABSOLUTE)).isTrue();
    }

    @Test
    void refusesToIssueWhenLessThanOneSecondLeft() {
        Instant halfSecondBefore = ABSOLUTE.minusMillis(500);

        assertThatThrownBy(() -> TokenLifetime.accessWindow(halfSecondBefore, ABSOLUTE, ACCESS_TTL))
            .isInstanceOf(IllegalStateException.class);
    }

}
