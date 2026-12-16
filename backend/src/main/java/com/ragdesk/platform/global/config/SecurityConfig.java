package com.ragdesk.platform.global.config;

import com.ragdesk.platform.global.auth.DevLoginFilter;
import jakarta.servlet.DispatcherType;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

// 스프링 설정 클래스. 공통 규칙만 두고, 실제 로그인(구글 OAuth2 + JWT)은 LoginSecurityModule로 끼움 [#10]
@Configuration
public class SecurityConfig {

    // 위젯 경로 전용 체인 (#30). 관리 체인보다 먼저 검사
    // - 방문자는 관리 로그인이 없고, 쿠키 대신 위젯 토큰을 헤더로 보냄 → JWT 해석·CSRF 없음
    // - 위젯 토큰 검증은 WidgetTokenVerifier가 컨트롤러에서 함 (관리 JWT와 상호 대체 불가: 이 체인엔 JWT 필터가 없음)
    // - iframe으로 떠야 하므로 X-Frame-Options를 끄고, 대신 iframe 응답에 챗봇별 CSP frame-ancestors를 붙임 (API-06-12)
    @Bean
    @Order(1)
    SecurityFilterChain widgetSecurityFilterChain(HttpSecurity http) throws Exception {
        return http
            // /widget-assets/**: 운영은 Nginx 정적 파일, 로컬은 WidgetLocalAssetsConfig (iframe이 같은 주소에서 받음)
            .securityMatcher("/widget/**", "/api/v1/widget/**", "/widget-assets/**")
            .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(AbstractHttpConfigurer::disable)
            .headers(headers -> headers.frameOptions(frame -> frame.disable()))
            .requestCache(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .build();
    }

    // 모든 HTTP 요청이 거치는 보안 필터 체인을 등록
    // exceptionResolver: 401·403도 GlobalExceptionHandler를 거쳐 공통 오류 형식(ErrorResponse)으로 응답하기 위해 사용
    // loginModule: 있으면 끼움 (@WebMvcTest에는 없음 → 기본 규칙 + 개발용 로그인만으로 동작) [#10]
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, Environment environment,
                                            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver,
                                            ObjectProvider<LoginSecurityModule> loginModule) throws Exception {
        // 로그인 안 됨(401)·권한 없음(403, CSRF 실패 포함)을 GlobalExceptionHandler로 넘김
        // 로그인 모듈(JWT 검사)도 같은 처리기를 쓰도록 변수로 분리 [#10]
        AuthenticationEntryPoint entryPoint = (request, response, e) ->
            exceptionResolver.resolveException(request, response, null, e);
        AccessDeniedHandler accessDeniedHandler = (request, response, e) ->
            exceptionResolver.resolveException(request, response, null, e);

        // 개발용 가짜 로그인은 local·test 프로파일에서만 켬 (운영 prod에서는 등록되지 않음)
        if (environment.matchesProfiles("local", "test")) {
            http.addFilterBefore(new DevLoginFilter(), AnonymousAuthenticationFilter.class);
        }

        // 실제 로그인: 구글 OAuth2 로그인 + JWT 검사 (account.auth.AuthSecurityCustomizer) [#10]
        LoginSecurityModule module = loginModule.getIfAvailable();
        if (module != null) {
            module.configure(http, entryPoint, accessDeniedHandler);
        }

        // #38 포트원 서버가 호출하는 웹훅 POST 경로를 인증·CSRF 설정에서 공통으로 사용한다.
        var portOneWebhook = PathPatternRequestMatcher.withDefaults()
            .matcher(HttpMethod.POST, "/api/v1/webhooks/portone");

        return http
            // 서버 세션(JSESSIONID)을 만들지 않음: 관리 API는 JWT Stateless (보안 정책 4장) [#10]
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                // 오류 처리용 내부 전달(/error)은 허용. 막으면 405·500 같은 오류가 전부 403으로 바뀜
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                // 상태 확인 주소는 로그인 없이 허용
                .requestMatchers("/api/health", "/actuator/health").permitAll()
                // 액세스 토큰 발급·로그아웃: refresh 쿠키로 동작하므로 Bearer 없이 허용 (CSRF는 적용) [#10]
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/refresh", "/api/v1/auth/logout").permitAll()
                // 브라우저가 Bearer 헤더 없이 websocket 업그레이드 요청
                .requestMatchers(HttpMethod.GET, "/ws").permitAll()
                // #38 포트원 웹훅의 인증은 WebhookService에서 원문 서명으로 검증한다.
                .requestMatchers(portOneWebhook).permitAll()
                // 그 밖의 요청은 모두 로그인 필요
                .anyRequest().authenticated())
            // CSRF 토큰을 React가 읽을 수 있는 쿠키(XSRF-TOKEN, HttpOnly 꺼짐)로 내려 주고,
            // React가 그 값을 X-XSRF-TOKEN 헤더로 그대로 보내면 통과시킴
            // (기본 처리기는 변형된 토큰만 받아 쿠키 값을 그대로 보내면 403이 됨)
            // #38 브라우저 CSRF 토큰 없이 호출되는 포트원 웹훅 POST만 검사에서 제외한다.
            .csrf(csrf -> csrf.ignoringRequestMatchers(portOneWebhook).spa())
            .exceptionHandling(exception -> exception
                .authenticationEntryPoint(entryPoint)
                .accessDeniedHandler(accessDeniedHandler))
            // 기본 로그인 화면 끄기
            .formLogin(AbstractHttpConfigurer::disable)
            // HTTP Basic 인증(브라우저 로그인 창) 끄기
            .httpBasic(AbstractHttpConfigurer::disable)
            // 위 설정으로 필터 체인 생성
            .build();
    }

}
