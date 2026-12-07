package com.ragdesk.platform.account.auth;

// 로그인 처리 후 보낼 프론트 경로 (#27 라우터와 맞출 것)
// 상대 경로: 운영 nginx·로컬 Vite 프록시 모두 프론트와 백엔드를 같은 주소로 보여 줌
final class LoginRedirects {

    static final String HOME = "/";
    static final String EMAIL_NOT_VERIFIED = "/login?error=email";
    static final String BLOCKED = "/login?error=blocked";
    static final String FAILED = "/login?error=failed";
    static final String LOGIN_PAGE = "/login";

    private LoginRedirects() {
    }

    static String forRejection(LoginRejectedException.Reason reason) {
        return switch (reason) {
            case EMAIL_NOT_VERIFIED -> EMAIL_NOT_VERIFIED;
            case ACCOUNT_BLOCKED -> BLOCKED;
        };
    }

}
