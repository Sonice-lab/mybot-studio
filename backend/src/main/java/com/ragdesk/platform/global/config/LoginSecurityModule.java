package com.ragdesk.platform.global.config;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

// SecurityConfig에 실제 로그인(구글 OAuth2 + JWT)을 끼우는 자리. 구현은 account.auth 패키지
// 분리 이유: @WebMvcTest는 일반 @Component를 만들지 않음 → 이 모듈 없이 기본 규칙 + DevLoginFilter로 동작
//   (로그인 부품이 필요한 DB·서비스 빈 없이 컨트롤러 테스트 가능)
// 모듈이 없어도 anyRequest().authenticated()는 유지 → 인증 없이 열리지 않고 401로 닫힘
public interface LoginSecurityModule {

    // 401·403은 SecurityConfig와 같은 처리기로 응답 (공통 오류 형식)
    void configure(HttpSecurity http, AuthenticationEntryPoint entryPoint, AccessDeniedHandler accessDeniedHandler)
        throws Exception;

}
