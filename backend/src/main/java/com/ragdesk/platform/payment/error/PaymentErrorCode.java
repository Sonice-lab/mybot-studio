package com.ragdesk.platform.payment.error;

import com.ragdesk.platform.global.error.ErrorCode;
import org.springframework.http.HttpStatus;

public enum PaymentErrorCode implements ErrorCode {

    PAYMENT_PENDING(HttpStatus.CONFLICT, "결제 결과를 확인 중입니다."),
    ORDER_EXPIRED(HttpStatus.CONFLICT, "결제 주문의 유효시간이 만료되었습니다."),
    PAYMENT_APPROVAL_FAILED(HttpStatus.CONFLICT, "결제 승인이 실패했습니다."),
    PAYMENT_CONFIRMATION_REJECTED(HttpStatus.CONFLICT, "결제 정보를 확인할 수 없습니다."),
    WEBHOOK_PROCESSING_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE,
        "결제 알림을 처리 중이거나 일시적으로 처리할 수 없습니다."),
    PAYMENT_GATEWAY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE,
        "현재 결제 연동을 사용할 수 없습니다.");

    private final HttpStatus status;
    private final String message;

    PaymentErrorCode(HttpStatus status, String message) {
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
