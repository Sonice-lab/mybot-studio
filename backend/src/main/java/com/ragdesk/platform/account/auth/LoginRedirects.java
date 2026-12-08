package com.ragdesk.platform.account.auth;

// 로그인 처리 후 보낼 프론트 경로 (#27 라우터와 맞출 것)
// 상대 경로: 운영 nginx·로컬 Vite 프록시 모두 프론트와 백엔드를 같은 주소로 보여 줌
final class LoginRedirects {

    static final String LOGIN_PAGE = "/login";
    // 성공도 P02로 보냄: P02의 PublicOnly 가드가 /me 결과로 역할별 첫 화면(P04·C01·O01)으로 이동시킴
    // "/"(P01 서비스 소개)는 가드가 없어 로그인 후에도 소개 화면에 머묾
    static final String AFTER_LOGIN = LOGIN_PAGE;
    static final String EMAIL_NOT_VERIFIED = "/login?error=email";
    static final String BLOCKED = "/login?error=blocked";
    static final String FAILED = "/login?error=failed";

    private LoginRedirects() {
    }

    static String forRejection(LoginRejectedException.Reason reason) {
        return switch (reason) {
            case EMAIL_NOT_VERIFIED -> EMAIL_NOT_VERIFIED;
            case ACCOUNT_BLOCKED -> BLOCKED;
        };
    }

}
