package com.ragdesk.platform.global.error;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

// 모든 모듈이 함께 쓰는 공통 오류 코드 (docs/conventions.md 6장의 HTTP 상태 기준)
public enum CommonErrorCode implements ErrorCode {

    INVALID_INPUT(HttpStatus.BAD_REQUEST, "입력값이 올바르지 않습니다."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "권한이 없습니다."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "대상을 찾을 수 없습니다."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 요청 방식입니다."),
    CONFLICT(HttpStatus.CONFLICT, "현재 상태에서는 처리할 수 없습니다."),
    TOO_MANY_REQUESTS(HttpStatus.TOO_MANY_REQUESTS, "요청이 너무 많습니다. 잠시 후 다시 시도해 주세요."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류가 발생했습니다.");

    private final HttpStatus status;
    private final String message;

    CommonErrorCode(HttpStatus status, String message) {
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

    // 스프링이 던지는 오류(404, 405, 415 등)를 상태 코드로 공통 코드에 대응
    // 목록에 없는 상태는 4xx면 INVALID_INPUT, 그 외는 INTERNAL_ERROR
    static CommonErrorCode from(HttpStatusCode statusCode) {
        for (CommonErrorCode code : values()) {
            if (code.status.value() == statusCode.value()) {
                return code;
            }
        }
        return statusCode.is4xxClientError() ? INVALID_INPUT : INTERNAL_ERROR;
    }

}
