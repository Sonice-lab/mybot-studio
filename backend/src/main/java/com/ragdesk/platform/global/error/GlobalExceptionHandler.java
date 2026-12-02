package com.ragdesk.platform.global.error;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

// 모든 예외를 ErrorResponse 한 가지 모양으로 바꿈
// - 업무 예외: BusinessException
// - 로그인·권한 실패: SecurityConfig가 이 클래스로 넘겨 줌
// - 스프링 기본 예외(입력 검증, 404, 405 등): 부모 클래스가 잡고 handleExceptionInternal에서 모양만 바꿈
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    ResponseEntity<ErrorResponse> handleBusiness(BusinessException e) {
        return toResponse(e.errorCode());
    }

    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<ErrorResponse> handleAuthentication(AuthenticationException e) {
        return toResponse(CommonErrorCode.UNAUTHORIZED);
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException e) {
        return toResponse(CommonErrorCode.FORBIDDEN);
    }

    // 예상하지 못한 오류: 원인은 로그에만 남기고 응답에는 공통 문구만 보냄
    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> handleUnexpected(Exception e) {
        log.error("처리하지 못한 오류", e);
        return toResponse(CommonErrorCode.INTERNAL_ERROR);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        CommonErrorCode errorCode = CommonErrorCode.from(statusCode);
        String message = errorCode.message();
        // @Valid 실패: 어떤 필드가 왜 틀렸는지 첫 번째 항목을 알려 줌 (예: "name: 공백일 수 없습니다")
        if (ex instanceof MethodArgumentNotValidException invalid) {
            FieldError fieldError = invalid.getBindingResult().getFieldError();
            if (fieldError != null) {
                message = fieldError.getField() + ": " + fieldError.getDefaultMessage();
            }
        }
        return ResponseEntity.status(statusCode).headers(headers).body(ErrorResponse.of(errorCode, message));
    }

    private ResponseEntity<ErrorResponse> toResponse(ErrorCode errorCode) {
        return ResponseEntity.status(errorCode.status()).body(ErrorResponse.of(errorCode, errorCode.message()));
    }

}
