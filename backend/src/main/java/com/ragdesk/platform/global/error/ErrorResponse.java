package com.ragdesk.platform.global.error;

import org.slf4j.MDC;

// 실패 응답 공통 형식: {"code":"QUOTE_EXPIRED","message":"...","requestId":"..."}
// requestId는 응답 헤더 X-Request-Id와 같은 값이라, 오류 문의 시 서버 로그를 찾는 데 씁니다
public record ErrorResponse(String code, String message, String requestId) {

    static ErrorResponse of(ErrorCode errorCode, String message) {
        return new ErrorResponse(errorCode.name(), message, MDC.get(RequestIdFilter.MDC_KEY));
    }

}
