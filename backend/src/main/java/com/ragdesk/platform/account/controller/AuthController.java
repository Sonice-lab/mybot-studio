package com.ragdesk.platform.account.controller;

import com.ragdesk.platform.account.auth.LoginSessionService;
import com.ragdesk.platform.account.auth.RefreshResult;
import jakarta.servlet.http.HttpServletRequest;

import com.ragdesk.platform.account.auth.RefreshCookies;
import com.ragdesk.platform.account.auth.TokenRefreshService;
import com.ragdesk.platform.account.dto.AccessTokenResponse;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.ApiResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final TokenRefreshService tokenRefreshService;
    private final LoginSessionService loginSessionService;
    private final RefreshCookies refreshCookies;

    public AuthController(TokenRefreshService tokenRefreshService, LoginSessionService loginSessionService,
                          RefreshCookies refreshCookies) {
        this.tokenRefreshService = tokenRefreshService;
        this.loginSessionService = loginSessionService;
        this.refreshCookies = refreshCookies;
    }

    // API-02-10 + 회전(#66): 새 Access Token은 본문, 새 refresh 토큰은 Set-Cookie. 응답은 캐시 금지
    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<AccessTokenResponse>> refresh(HttpServletRequest request) {
        // 거절 이유만 남김 (토큰·쿠키 값은 절대 남기지 않음). 응답은 이유와 상관없이 공통 401
        String refreshToken = refreshCookies.read(request).orElseThrow(() -> {
            log.info("refresh rejected: reason={}", refreshCookies.isPresent(request) ? "BAD_FORMAT" : "NO_COOKIE");
            return new BusinessException(CommonErrorCode.UNAUTHENTICATED);
        });
        RefreshResult result = tokenRefreshService.refresh(refreshToken);
        ResponseCookie cookie = refreshCookies.create(
            result.session().refreshToken(), result.session().absoluteExpiry());
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .header(HttpHeaders.SET_COOKIE, cookie.toString())
            .body(ApiResponse.of(AccessTokenResponse.of(result.accessToken())));
    }

    // API-02-06 (#66): 쿠키가 있으면 DB 세션 폐기, 쿠키는 항상 삭제. 이미 로그아웃된 상태도 204
    // 액세스 토큰이 만료돼도 로그아웃할 수 있도록 로그인 없이 허용 (SecurityConfig), CSRF는 적용
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        refreshCookies.read(request).ifPresent(loginSessionService::logout);
        return ResponseEntity.noContent()
            .header(HttpHeaders.SET_COOKIE, refreshCookies.expire().toString())
            .build();
    }

}
