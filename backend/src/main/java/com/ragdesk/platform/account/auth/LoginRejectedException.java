package com.ragdesk.platform.account.auth;

// 로그인 거절 → 로그인 처리 핸들러가 잡아서 이유에 맞는 화면으로 리디렉션 (세션·토큰 발급 안 함)
// API 응답이 아니라 리디렉션으로 끝나므로 BusinessException(공통 오류 응답)을 쓰지 않음
public class LoginRejectedException extends RuntimeException {

    public enum Reason {
        EMAIL_NOT_VERIFIED,
        ACCOUNT_BLOCKED
    }

    private final Reason reason;

    public LoginRejectedException(Reason reason) {
        super("로그인 거절: " + reason);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }

}
