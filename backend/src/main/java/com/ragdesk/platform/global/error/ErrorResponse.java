package com.ragdesk.platform.global.error;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.slf4j.MDC;

// 실패 응답 공통 형식 (docs/api.md 1장): {"code":"QUOTE_EXPIRED","message":"...","requestId":"..."}
// 입력 검증 실패만 fieldErrors:[{field,message}]를 함께 보내고, 그 외에는 이 항목을 생략합니다
// requestId는 응답 헤더 X-Request-Id와 같은 값이라, 오류 문의 시 서버 로그를 찾는 데 씁니다
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponse(String code, String message, String requestId, List<FieldErrorItem> fieldErrors) {

    public record FieldErrorItem(String field, String message) {
    }

    static ErrorResponse of(ErrorCode errorCode) {
        return of(errorCode, null);
    }

    static ErrorResponse of(ErrorCode errorCode, List<FieldErrorItem> fieldErrors) {
        return new ErrorResponse(errorCode.name(), errorCode.message(), MDC.get(RequestIdFilter.MDC_KEY), fieldErrors);
    }

}
