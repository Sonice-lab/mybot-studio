package com.ragdesk.platform.account.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

class CookieOAuth2AuthorizationRequestRepositoryTest {

    private static final String SECRET = "test-only-jwt-secret-0123456789abcdef";
    private static final Instant NOW = Instant.parse("2026-12-04T03:00:00Z");

    @Test
    void savedRequestComesBackWithSameState() {
        String header = save(repoAt(NOW), googleRequest("state-123"));

        OAuth2AuthorizationRequest loaded = repoAt(NOW.plusSeconds(60)).loadAuthorizationRequest(requestWith(header));

        assertThat(loaded).isNotNull();
        assertThat(loaded.getState()).isEqualTo("state-123");
        assertThat(loaded.getClientId()).isEqualTo("test-client");
    }

    @Test
    void cookieAttributesFitTheOAuthRedirect() {
        String header = save(repoAt(NOW), googleRequest("s"));

        assertThat(header)
            .startsWith("rd_oauth2_req=")
            .contains("Path=/login/oauth2")
            .contains("Max-Age=180")
            .contains("HttpOnly")
            .contains("SameSite=Lax"); // Strict면 구글에서 돌아올 때 쿠키가 안 붙음
    }

    @Test
    void expiredAfterThreeMinutes() {
        String header = save(repoAt(NOW), googleRequest("s"));

        assertThat(repoAt(NOW.plus(Duration.ofMinutes(3))).loadAuthorizationRequest(requestWith(header))).isNull();
    }

    @Test
    void tamperedCookieIsIgnored() {
        String header = save(repoAt(NOW), googleRequest("s"));
        String value = cookieValue(header);
        int i = value.indexOf('.') - 5; // 내용 부분 한 글자
        String tampered = value.substring(0, i) + (value.charAt(i) == 'A' ? 'B' : 'A') + value.substring(i + 1);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("rd_oauth2_req", tampered));

        assertThat(repoAt(NOW).loadAuthorizationRequest(request)).isNull();
    }

    @Test
    void validlySignedButNotAllowedClassIsRejected() throws Exception {
        // 서명은 맞지만(=비밀키가 샌 상황 가정) 허용 목록 밖 클래스가 든 값 → 필터가 막아야 함
        SignedCookieCodec codec = new SignedCookieCodec(
            SignedCookieCodec.deriveKey(SECRET, "oauth2-authorization-request"));
        String value = codec.sign(gzipSerialize(LocalDate.of(2026, 12, 4)), NOW.plusSeconds(60));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("rd_oauth2_req", value));

        assertThat(repoAt(NOW).loadAuthorizationRequest(request)).isNull();
    }

    @Test
    void removeReturnsRequestAndDeletesCookie() {
        String header = save(repoAt(NOW), googleRequest("state-1"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        OAuth2AuthorizationRequest removed = repoAt(NOW).removeAuthorizationRequest(requestWith(header), response);

        assertThat(removed.getState()).isEqualTo("state-1");
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0").contains("Path=/login/oauth2");
    }

    @Test
    void savingNullDeletesCookie() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        repoAt(NOW).saveAuthorizationRequest(null, new MockHttpServletRequest(), response);

        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");
    }

    @Test
    void tooLargeRequestFailsLoudly() {
        OAuth2AuthorizationRequest huge = OAuth2AuthorizationRequest.from(googleRequest("s"))
            .additionalParameters(p -> {
                for (int i = 0; i < 300; i++) {
                    p.put("p" + i, UUID.randomUUID().toString()); // 무작위라 압축이 잘 안 됨
                }
            })
            .build();

        assertThatThrownBy(() -> save(repoAt(NOW), huge)).isInstanceOf(IllegalStateException.class);
    }

    private static CookieOAuth2AuthorizationRequestRepository repoAt(Instant now) {
        AuthProperties properties = new AuthProperties(SECRET, "ragdesk", Duration.ofMinutes(30), Duration.ofDays(7), true);
        return new CookieOAuth2AuthorizationRequestRepository(properties, Clock.fixed(now, ZoneOffset.UTC));
    }

    private static OAuth2AuthorizationRequest googleRequest(String state) {
        return OAuth2AuthorizationRequest.authorizationCode()
            .authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
            .clientId("test-client")
            .redirectUri("http://localhost:8080/login/oauth2/code/google")
            .scopes(Set.of("openid", "email", "profile"))
            .state(state)
            .attributes(a -> a.put("registration_id", "google"))
            .build();
    }

    // save 후 응답의 Set-Cookie 헤더 문자열
    private static String save(CookieOAuth2AuthorizationRequestRepository repo, OAuth2AuthorizationRequest req) {
        MockHttpServletResponse response = new MockHttpServletResponse();
        repo.saveAuthorizationRequest(req, new MockHttpServletRequest(), response);
        return response.getHeader(HttpHeaders.SET_COOKIE);
    }

    // Set-Cookie 헤더 → 다음 요청에 실려 오는 쿠키
    private static MockHttpServletRequest requestWith(String setCookieHeader) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("rd_oauth2_req", cookieValue(setCookieHeader)));
        return request;
    }

    private static String cookieValue(String setCookieHeader) {
        return setCookieHeader.substring(setCookieHeader.indexOf('=') + 1, setCookieHeader.indexOf(';'));
    }

    private static byte[] gzipSerialize(Object o) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(new GZIPOutputStream(bytes))) {
            out.writeObject(o);
        }
        return bytes.toByteArray();
    }

}
