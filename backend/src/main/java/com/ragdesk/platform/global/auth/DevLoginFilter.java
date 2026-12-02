package com.ragdesk.platform.global.auth;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

// 개발용 가짜 로그인 (local·test 프로파일에서만 SecurityConfig가 등록, 운영에서는 없음)
// 요청 헤더로 로그인한 척: X-Dev-User-Id: 1, X-Dev-Role: CLIENT 또는 OPERATOR (생략 시 CLIENT)
// shortcut: 회원 테이블 존재 여부를 확인하지 않음, 구글 로그인(JWT) PR에서 이 필터를 삭제하고 교체
// 빈(@Component)으로 만들지 않는 이유: 빈이면 서블릿 필터로도 자동 등록되어 프로파일과 상관없이 실행됨
public class DevLoginFilter extends OncePerRequestFilter {

    public static final String USER_ID_HEADER = "X-Dev-User-Id";
    public static final String ROLE_HEADER = "X-Dev-Role";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String userId = request.getHeader(USER_ID_HEADER);
        if (userId != null) {
            try {
                String roleHeader = request.getHeader(ROLE_HEADER);
                Role role = roleHeader == null ? Role.CLIENT : Role.valueOf(roleHeader);
                LoginUser loginUser = new LoginUser(Long.parseLong(userId), role);

                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                        loginUser, null, List.of(new SimpleGrantedAuthority(role.authority()))));
                SecurityContextHolder.setContext(context);
            } catch (IllegalArgumentException ignored) {
                // 숫자가 아닌 ID나 없는 역할이면 로그인하지 않은 요청으로 처리 → 보호된 주소는 401
            }
        }
        chain.doFilter(request, response);
    }

}
