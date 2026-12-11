package com.ragdesk.platform.account.auth;

import java.time.Instant;

// 로그인 결과: 쿠키에 넣을 refresh 토큰 원문과 세션 절대 만료 시각
// 원문은 이 객체에만 잠깐 있고 DB에는 해시만 저장됨 → 로그에 찍히지 않도록 toString 가림
public record LoginSession(String refreshToken, Instant absoluteExpiry) {

    @Override
    public String toString() {
        return "LoginSession[refreshToken=***, absoluteExpiry=" + absoluteExpiry + "]";
    }

}
