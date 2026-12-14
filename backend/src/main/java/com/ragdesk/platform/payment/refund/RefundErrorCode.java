package com.ragdesk.platform.payment.refund;

import com.ragdesk.platform.global.error.ErrorCode;
import org.springframework.http.HttpStatus;

// 환불 전용 오류 코드 (#31, 결제 PaymentErrorCode와 분리). 공통 코드(INVALID_STATE 등)는 CommonErrorCode
public enum RefundErrorCode implements ErrorCode {

    REFUND_NOT_ELIGIBLE(HttpStatus.CONFLICT, "환불을 신청할 수 없는 결제입니다.");

    private final HttpStatus status;
    private final String message;

    RefundErrorCode(HttpStatus status, String message) {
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
