package com.ragdesk.platform.account.auth;

import java.io.IOException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.RedirectStrategy;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

// 구글 로그인 실패 (사용자 취소 access_denied, state 불일치, 코드 교환·ID 토큰 검증 실패) → 로그인 화면
// 이유는 로그에만 남기고 화면에는 "실패"만 전달 (내부 사정을 URL로 노출하지 않음)
@Component
public class LoginFailureHandler implements AuthenticationFailureHandler {

    private static final Logger log = LoggerFactory.getLogger(LoginFailureHandler.class);

    private final RedirectStrategy redirectStrategy = new DefaultRedirectStrategy();

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        String code = exception instanceof OAuth2AuthenticationException oauth2
            ? oauth2.getError().getErrorCode()
            : exception.getClass().getSimpleName();
        log.info("구글 로그인 실패: {}", code);
        redirectStrategy.sendRedirect(request, response, LoginRedirects.FAILED);
    }

}
