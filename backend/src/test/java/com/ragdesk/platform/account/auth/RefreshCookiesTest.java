package com.ragdesk.platform.account.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseCookie;
import org.springframework.mock.web.MockHttpServletRequest;

class RefreshCookiesTest {

    private static final Instant LOGIN_AT = Instant.parse("2026-12-04T03:00:00Z");
    private static final Instant ABSOLUTE = LOGIN_AT.plus(Duration.ofDays(7));

    @Test
    void createsCookieWithSecurityAttributes() {
        String token = RefreshTokenCodec.newToken();

        String header = cookiesAt(LOGIN_AT, true).create(token, ABSOLUTE).toString();

        assertThat(header)
            .startsWith("rd_refresh=" + token)
            .contains("Path=/api/v1/auth")
            .contains("Max-Age=604800") // 7일
            .contains("HttpOnly")
            .contains("Secure")
            .contains("SameSite=Strict");
    }

    @Test
    void cookieLivesOnlyUntilAbsoluteExpiry() {
        Instant oneHourBeforeEnd = ABSOLUTE.minus(Duration.ofHours(1));

        ResponseCookie cookie = cookiesAt(oneHourBeforeEnd, true).create(RefreshTokenCodec.newToken(), ABSOLUTE);

        assertThat(cookie.getMaxAge()).isEqualTo(Duration.ofHours(1));
    }

    @Test
    void refusesToCreateAfterAbsoluteExpiry() {
        assertThatThrownBy(() -> cookiesAt(ABSOLUTE, true).create(RefreshTokenCodec.newToken(), ABSOLUTE))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void secureCanBeTurnedOffForLocalHttp() {
        String header = cookiesAt(LOGIN_AT, false).create(RefreshTokenCodec.newToken(), ABSOLUTE).toString();

        assertThat(header).doesNotContain("Secure");
    }

    @Test
    void expireUsesSameNameAndPath() {
        String header = cookiesAt(LOGIN_AT, true).expire().toString();

        assertThat(header).startsWith("rd_refresh=;").contains("Path=/api/v1/auth").contains("Max-Age=0");
    }

    @Test
    void readsOnlyWellFormedRefreshCookie() {
        RefreshCookies cookies = cookiesAt(LOGIN_AT, true);
        String token = RefreshTokenCodec.newToken();

        assertThat(cookies.read(requestWith(new Cookie("rd_refresh", token)))).contains(token);
        assertThat(cookies.read(new MockHttpServletRequest())).isEmpty();                              // 쿠키 없음
        assertThat(cookies.read(requestWith(new Cookie("other", token)))).isEmpty();                   // 다른 이름
        assertThat(cookies.read(requestWith(new Cookie("rd_refresh", "not-a-real-token")))).isEmpty(); // 형식 틀림
    }

    private static RefreshCookies cookiesAt(Instant now, boolean secure) {
        AuthProperties properties = new AuthProperties(
            "test-only-jwt-secret-0123456789abcdef", "ragdesk", Duration.ofMinutes(30), Duration.ofDays(7), secure);
        return new RefreshCookies(properties, Clock.fixed(now, ZoneOffset.UTC));
    }

    private static MockHttpServletRequest requestWith(Cookie cookie) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(cookie);
        return request;
    }

}
