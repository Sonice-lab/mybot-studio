package com.ragdesk.platform.account.auth;

import java.io.IOException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.RedirectStrategy;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

// 구글 로그인 성공 → 회원 확인 → 세션 시작 → refresh 쿠키 → 프론트 첫 화면
// 액세스 토큰은 주지 않음 (프론트가 /api/v1/auth/refresh로 받음, 커밋 13 설명)
// 기본 핸들러(SavedRequest…)를 쓰지 않는 이유: "가려던 주소" 저장에 서버 세션이 필요함
@Component
public class LoginSuccessHandler implements AuthenticationSuccessHandler {

    private final GoogleIdentityService identityService;
    private final LoginSessionService loginSessionService;
    private final RefreshCookies refreshCookies;
    private final RedirectStrategy redirectStrategy = new DefaultRedirectStrategy();

    public LoginSuccessHandler(GoogleIdentityService identityService, LoginSessionService loginSessionService,
                               RefreshCookies refreshCookies) {
        this.identityService = identityService;
        this.loginSessionService = loginSessionService;
        this.refreshCookies = refreshCookies;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        OidcUser user = (OidcUser) authentication.getPrincipal();
        GoogleIdentity identity = new GoogleIdentity(
            user.getIssuer().toString(),
            user.getSubject(),
            user.getEmail(),
            Boolean.TRUE.equals(user.getEmailVerified()));

        try {
            long memberId = identityService.resolveMemberId(identity);
            LoginSession session = loginSessionService.start(memberId);
            response.addHeader(HttpHeaders.SET_COOKIE,
                refreshCookies.create(session.refreshToken(), session.absoluteExpiry()).toString());
            redirectStrategy.sendRedirect(request, response, LoginRedirects.AFTER_LOGIN);
        } catch (LoginRejectedException e) {
            // 거절된 시도 = 로그아웃 상태 (이전 계정으로 조용히 다시 들어가지 않게)
            response.addHeader(HttpHeaders.SET_COOKIE, refreshCookies.expire().toString());
            redirectStrategy.sendRedirect(request, response, LoginRedirects.forRejection(e.reason()));
        }
    }

}
