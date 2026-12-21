package com.ragdesk.platform.account.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import java.util.regex.Pattern;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

// Refresh Token 쿠키 만들기·지우기·읽기 (docs/security-policy.md 부록: Secure·HttpOnly 쿠키, 7일 절대 만료)
// 문서에 없어 여기서 정한 것: 이름 rd_refresh, SameSite=Strict(1차 CSRF 방어), Path=/api/v1/auth(노출 최소화)
@Component
public class RefreshCookies {

    static final String NAME = "rd_refresh";
    static final String PATH = "/api/v1/auth";

    // RefreshTokenCodec.newToken() 형식 (base64url 43글자). 다른 값은 읽지 않음
    private static final Pattern TOKEN_FORMAT = Pattern.compile("[A-Za-z0-9_-]{43}");

    private final AuthProperties properties;
    private final Clock clock;

    public RefreshCookies(AuthProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    // 로그인 성공 시 응답에 Set-Cookie로 붙임. 쿠키 수명 = 로그인 절대 만료까지
    public ResponseCookie create(String refreshToken, Instant absoluteExpiry) {
        long maxAge = Duration.between(clock.instant(), absoluteExpiry).toSeconds(); // 버림: 세션보다 오래 살지 않게
        if (maxAge < 1) {
            throw new IllegalStateException("로그인 유효 기간이 끝났습니다");
        }
        return base(refreshToken).maxAge(maxAge).build();
    }

    // 쿠키 삭제: 같은 이름·경로로 Max-Age=0 (경로가 다르면 브라우저가 다른 쿠키로 보고 안 지움)
    public ResponseCookie expire() {
        return base("").maxAge(0).build();
    }

    private ResponseCookie.ResponseCookieBuilder base(String value) {
        return ResponseCookie.from(NAME, value)
            .httpOnly(true)
            .secure(properties.cookieSecure())
            .sameSite("Strict")
            .path(PATH);
    }

    // /auth/refresh 요청에서 원문 꺼내기. 없거나 형식이 다르면 빈 값 → 호출하는 쪽에서 401
    public Optional<String> read(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        return Arrays.stream(cookies)
            .filter(c -> NAME.equals(c.getName()))
            .map(Cookie::getValue)
            .filter(v -> v != null && TOKEN_FORMAT.matcher(v).matches())
            .findFirst();
    }

    // 실패 이유 로그용 (#66 후속): 형식과 상관없이 rd_refresh 쿠키가 요청에 붙어 왔는지
    public boolean isPresent(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        return cookies != null && Arrays.stream(cookies).anyMatch(c -> NAME.equals(c.getName()));
    }
}
