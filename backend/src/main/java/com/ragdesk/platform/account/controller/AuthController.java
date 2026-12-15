package com.ragdesk.platform.account.controller;

import com.ragdesk.platform.account.auth.RefreshResult;
import jakarta.servlet.http.HttpServletRequest;

import com.ragdesk.platform.account.auth.RefreshCookies;
import com.ragdesk.platform.account.auth.TokenRefreshService;
import com.ragdesk.platform.account.dto.AccessTokenResponse;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.ApiResponse;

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

    private final TokenRefreshService tokenRefreshService;
    private final RefreshCookies refreshCookies;

    public AuthController(TokenRefreshService tokenRefreshService, RefreshCookies refreshCookies) {
        this.tokenRefreshService = tokenRefreshService;
        this.refreshCookies = refreshCookies;
    }

    // API-02-10 + 회전(#66): 새 Access Token은 본문, 새 refresh 토큰은 Set-Cookie. 응답은 캐시 금지
    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<AccessTokenResponse>> refresh(HttpServletRequest request) {
        String refreshToken = refreshCookies.read(request)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHENTICATED));
        RefreshResult result = tokenRefreshService.refresh(refreshToken);
        ResponseCookie cookie = refreshCookies.create(
            result.session().refreshToken(), result.session().absoluteExpiry());
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .header(HttpHeaders.SET_COOKIE, cookie.toString())
            .body(ApiResponse.of(AccessTokenResponse.of(result.accessToken())));
    }
    // API-02-06 (1차): refresh 쿠키만 만료 → 새로고침해도 다시 로그인되지 않음
    // 세션(DB) 폐기는 P1 #66 — 1차에서는 쿠키를 지운 브라우저만 로그아웃
    // 액세스 토큰이 만료돼도 로그아웃할 수 있도록 로그인 없이 허용 (SecurityConfig), CSRF는 적용
    @PostMapping("/logout")
    public ResponseEntity<Void> logout() {
        return ResponseEntity.noContent()
            .header(HttpHeaders.SET_COOKIE, refreshCookies.expire().toString())
            .build();
    }

}
