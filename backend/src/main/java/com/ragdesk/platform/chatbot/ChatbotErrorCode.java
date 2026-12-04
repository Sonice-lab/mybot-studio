package com.ragdesk.platform.chatbot;

import com.ragdesk.platform.global.error.ErrorCode;
import org.springframework.http.HttpStatus;

public enum ChatbotErrorCode implements ErrorCode {

    INVALID_ORIGIN(HttpStatus.BAD_REQUEST, "허용 도메인 형식이 올바르지 않습니다."),
    REFUND_BLOCKED(HttpStatus.CONFLICT, "환불 진행 중에는 챗봇을 켤 수 없습니다.");

    private final HttpStatus status;
    private final String message;

    ChatbotErrorCode(HttpStatus status, String message) {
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
