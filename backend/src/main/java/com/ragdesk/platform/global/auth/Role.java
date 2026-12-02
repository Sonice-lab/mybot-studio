package com.ragdesk.platform.global.auth;

// 로그인 사용자 역할 (docs/erd.md members.role, docs/api.md 1장: C=CLIENT, O=ADMIN)
// 방문자(위젯)는 로그인 사용자가 아니라 여기에 없음
public enum Role {

    CLIENT,
    ADMIN;

    // 스프링 시큐리티 권한 이름. hasRole("ADMIN")은 "ROLE_ADMIN"을 찾음
    public String authority() {
        return "ROLE_" + name();
    }

}
