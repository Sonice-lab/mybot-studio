package com.ragdesk.platform.global.error;

// 업무 규칙 위반을 알리는 예외
// 서비스에서 throw new BusinessException(PaymentErrorCode.QUOTE_EXPIRED) 처럼 던지면
// GlobalExceptionHandler가 ErrorCode의 상태 코드와 문구로 응답합니다
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    public BusinessException(ErrorCode errorCode) {
        super(errorCode.message());
        this.errorCode = errorCode;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

}
