package com.ragdesk.platform.account.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.ragdesk.platform.global.config.LoginSecurityModule;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

// SecurityConfig에 끼우는 실제 로그인
// 1) 구글 OAuth2 로그인: state는 서명 쿠키(커밋 9), 성공 → 세션 시작·refresh 쿠키(커밋 15), 실패 → /login?error
// 2) API 요청: Authorization: Bearer <accessToken> → JwtDecoder(서명·만료) → AccessTokenAuthenticator(세션·계정 상태)
@Component
public class AuthSecurityCustomizer implements LoginSecurityModule {

    private final CookieOAuth2AuthorizationRequestRepository authorizationRequestRepository;
    private final LoginSuccessHandler successHandler;
    private final LoginFailureHandler failureHandler;
    private final AccessTokenAuthenticator accessTokenAuthenticator;

    public AuthSecurityCustomizer(CookieOAuth2AuthorizationRequestRepository authorizationRequestRepository,
                                  LoginSuccessHandler successHandler, LoginFailureHandler failureHandler,
                                  AccessTokenAuthenticator accessTokenAuthenticator) {
        this.authorizationRequestRepository = authorizationRequestRepository;
        this.successHandler = successHandler;
        this.failureHandler = failureHandler;
        this.accessTokenAuthenticator = accessTokenAuthenticator;
    }

    @Override
    public void configure(HttpSecurity http, AuthenticationEntryPoint entryPoint,
                          AccessDeniedHandler accessDeniedHandler) throws Exception {
        http
            .oauth2Login(login -> login
                // 스프링 기본 로그인 화면 생성 끄기 (실제 /login 화면은 프론트)
                .loginPage(LoginRedirects.LOGIN_PAGE)
                // 서버 세션 대신 서명 쿠키에 인가 요청(state·nonce) 보관
                .authorizationEndpoint(endpoint -> endpoint
                    .authorizationRequestRepository(authorizationRequestRepository))
                // 구글 액세스 토큰을 서버 메모리에 보관하지 않음 (로그인 후 구글 API를 부르지 않음)
                .authorizedClientRepository(new DiscardingAuthorizedClientRepository())
                .successHandler(successHandler)
                .failureHandler(failureHandler))
            .oauth2ResourceServer(resource -> resource
                .jwt(jwt -> jwt.jwtAuthenticationConverter(accessTokenAuthenticator::authenticate))
                // 토큰 없음·만료·세션 불일치·차단 → 공통 401 형식
                .authenticationEntryPoint(entryPoint)
                .accessDeniedHandler(accessDeniedHandler));
    }

    // 로그인에 쓴 구글 토큰을 저장하지 않는 저장소 (기본값은 서버 메모리 Map에 계속 보관)
    private static final class DiscardingAuthorizedClientRepository implements OAuth2AuthorizedClientRepository {

        @Override
        public <T extends OAuth2AuthorizedClient> T loadAuthorizedClient(String clientRegistrationId,
                                                                         Authentication principal, HttpServletRequest request) {
            return null;
        }

        @Override
        public void saveAuthorizedClient(OAuth2AuthorizedClient authorizedClient, Authentication principal,
                                         HttpServletRequest request, HttpServletResponse response) {
            // 저장하지 않음
        }

        @Override
        public void removeAuthorizedClient(String clientRegistrationId, Authentication principal,
                                           HttpServletRequest request, HttpServletResponse response) {
            // 저장한 것이 없음
        }

    }

}
