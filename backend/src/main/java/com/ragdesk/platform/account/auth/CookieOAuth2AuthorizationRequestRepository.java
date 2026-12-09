package com.ragdesk.platform.account.auth;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.Optional;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.stereotype.Component;

// 세션 없이 OAuth 로그인 요청(state 등)을 보관 (보안 정책: JWT Stateless, OAuth state 검증 유지)
// 구글로 보낼 때 서명 쿠키에 저장 → 돌아왔을 때 꺼내서 스프링이 state 비교 → 즉시 삭제(한 번만 사용)
// 자바 역직렬화 위험 대비: 1) 서명 확인 후에만 복원 2) 허용한 클래스만 복원(ObjectInputFilter)
@Component
public class CookieOAuth2AuthorizationRequestRepository
    implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

    static final String NAME = "rd_oauth2_req";
    static final String PATH = "/login/oauth2";
    static final Duration TTL = Duration.ofMinutes(3);
    static final int MAX_COOKIE_VALUE_LENGTH = 3800; // 브라우저 쿠키 한도(약 4KB) 아래로

    // OAuth 요청 객체에 필요한 클래스만 허용, 나머지(!*)는 모두 거절
    // maxbytes: 압축을 풀어 읽는 양의 상한 (작은 쿠키가 거대하게 풀리는 압축 폭탄 방지)
    private static final ObjectInputFilter ALLOWLIST = ObjectInputFilter.Config.createFilter(
        "maxdepth=10;maxrefs=500;maxbytes=65536;"
            + "org.springframework.security.oauth2.core.**;java.util.*;java.lang.*;!*");

    private final SignedCookieCodec codec;
    private final AuthProperties properties;
    private final Clock clock;

    public CookieOAuth2AuthorizationRequestRepository(AuthProperties properties, Clock clock) {
        this.codec = new SignedCookieCodec(
            SignedCookieCodec.deriveKey(properties.jwtSecret(), "oauth2-authorization-request"));
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
        return readCookie(request)
            .flatMap(value -> codec.verify(value, clock.instant())) // 서명·만료 확인이 먼저
            .flatMap(CookieOAuth2AuthorizationRequestRepository::deserialize)
            .orElse(null); // 인터페이스 약속: 없으면 null → 스프링이 로그인 실패 처리
    }

    @Override
    public void saveAuthorizationRequest(OAuth2AuthorizationRequest authorizationRequest,
                                         HttpServletRequest request, HttpServletResponse response) {
        if (authorizationRequest == null) { // 인터페이스 약속: null이면 삭제
            response.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
            return;
        }
        String value = codec.sign(serialize(authorizationRequest), clock.instant().plus(TTL));
        if (value.length() > MAX_COOKIE_VALUE_LENGTH) {
            // 브라우저가 조용히 버리면 원인을 찾기 어려우므로 저장 단계에서 바로 알림
            throw new IllegalStateException("OAuth 로그인 요청이 쿠키 크기 한도를 넘었습니다: " + value.length());
        }
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(value, TTL).toString());
    }

    @Override
    public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request,
                                                                 HttpServletResponse response) {
        OAuth2AuthorizationRequest loaded = loadAuthorizationRequest(request);
        // 성공·실패와 상관없이 지움: 같은 state를 다시 쓰지 못하게
        response.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
        return loaded;
    }

    private static byte[] serialize(OAuth2AuthorizationRequest authorizationRequest) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(new GZIPOutputStream(bytes))) {
            out.writeObject(authorizationRequest);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray(); // try가 끝나며 close → GZIP 마무리 바이트까지 기록된 뒤에 꺼냄
    }

    // 서명이 확인된 바이트만 들어옴. 그래도 허용 목록 밖의 클래스·형식 오류는 전부 "없음"으로 처리
    private static Optional<OAuth2AuthorizationRequest> deserialize(byte[] bytes) {
        try (ObjectInputStream in = new ObjectInputStream(new GZIPInputStream(new ByteArrayInputStream(bytes)))) {
            in.setObjectInputFilter(ALLOWLIST); // readObject 전에 걸어야 함
            Object restored = in.readObject();
            return restored instanceof OAuth2AuthorizationRequest r ? Optional.of(r) : Optional.empty();
        } catch (IOException | ClassNotFoundException | RuntimeException e) {
            return Optional.empty(); // 허용 목록 위반은 InvalidClassException(IOException)으로 옴
        }
    }

    private Optional<String> readCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        return Arrays.stream(cookies).filter(c -> NAME.equals(c.getName())).map(Cookie::getValue).findFirst();
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(NAME, value)
            .httpOnly(true)
            .secure(properties.cookieSecure())
            .sameSite("Lax") // 구글에서 돌아오는 이동에 쿠키가 붙어야 함 (Strict면 로그인 실패)
            .path(PATH)
            .maxAge(maxAge)
            .build();
    }

}
