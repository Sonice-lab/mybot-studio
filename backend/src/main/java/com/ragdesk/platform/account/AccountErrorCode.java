package com.ragdesk.platform.account;

import com.ragdesk.platform.global.error.ErrorCode;
import org.springframework.http.HttpStatus;

// account 모듈 업무 오류 코드 (코드 이름·상태는 docs/api.md 15장 기준)
// 비로그인 401, 역할 불일치 403은 CommonErrorCode(UNAUTHENTICATED, FORBIDDEN)를 그대로 씁니다
public enum AccountErrorCode implements ErrorCode {

    // 고객이 필수정보를 아직 입력하지 않음. 프론트는 이 code를 보고 필수정보 입력 화면으로 보냄
    // 이 상태에서 허용되는 경로: GET /me, PUT /me/profile, 로그아웃 (docs/detailed-design.md 3장)
    PROFILE_REQUIRED(HttpStatus.FORBIDDEN, "필수 정보를 먼저 입력해 주세요.");

    private final HttpStatus status;
    private final String message;

    AccountErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    @Override
    public HttpStatus status() {
        return status;
    }

    @Override
    public String message() {
        return message;
    }

}
