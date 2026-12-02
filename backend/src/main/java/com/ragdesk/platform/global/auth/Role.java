package com.ragdesk.platform.global.auth;

// 로그인 사용자 역할 (docs/security-policy.md 2장). 방문자(위젯)는 로그인 사용자가 아니라 여기에 없음
public enum Role {

    CLIENT,
    OPERATOR;

    // 스프링 시큐리티 권한 이름. hasRole("OPERATOR")는 "ROLE_OPERATOR"를 찾음
    public String authority() {
        return "ROLE_" + name();
    }

}
