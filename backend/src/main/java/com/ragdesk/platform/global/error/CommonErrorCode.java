package com.ragdesk.platform.global.error;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

// 모든 모듈이 함께 쓰는 공통 오류 코드 (코드 이름·상태는 docs/api.md 15장 기준)
// 업무 코드(QUOTE_EXPIRED, REFUND_BLOCKED 등)는 각 모듈의 ErrorCode enum에 둡니다
public enum CommonErrorCode implements ErrorCode {

    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "입력값이 올바르지 않습니다."),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "권한이 없습니다."),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "대상을 찾을 수 없습니다."),
    INVALID_STATE(HttpStatus.CONFLICT, "현재 상태에서는 처리할 수 없습니다."),
    PAYLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "요청 크기가 너무 큽니다."),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "요청이 너무 많습니다. 잠시 후 다시 시도해 주세요."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류가 발생했습니다."),
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "서비스를 잠시 사용할 수 없습니다.");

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

    // 스프링이 던지는 오류(400, 404, 413 등)를 상태 코드로 공통 코드에 대응
    // 명세에 없는 상태(405, 415 등)는 4xx면 VALIDATION_FAILED, 그 외는 INTERNAL_ERROR. HTTP 상태는 원래 값 유지
    static CommonErrorCode from(HttpStatusCode statusCode) {
        for (CommonErrorCode code : values()) {
            if (code.status.value() == statusCode.value()) {
                return code;
            }
        }
        return statusCode.is4xxClientError() ? VALIDATION_FAILED : INTERNAL_ERROR;
    }

}
