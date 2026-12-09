package com.ragdesk.platform.global.config;

import com.ragdesk.platform.global.auth.DevLoginFilter;
import jakarta.servlet.DispatcherType;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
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

// 스프링 설정 클래스. 공통 규칙만 두고, 실제 로그인(구글 OAuth2 + JWT)은 LoginSecurityModule로 끼움 [#10]
@Configuration
public class SecurityConfig {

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
                // 그 밖의 요청은 모두 로그인 필요
                .anyRequest().authenticated())
            // CSRF 토큰을 React가 읽을 수 있는 쿠키(XSRF-TOKEN, HttpOnly 꺼짐)로 내려 주고,
            // React가 그 값을 X-XSRF-TOKEN 헤더로 그대로 보내면 통과시킴
            // (기본 처리기는 변형된 토큰만 받아 쿠키 값을 그대로 보내면 403이 됨)
            .csrf(csrf -> csrf.spa())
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
