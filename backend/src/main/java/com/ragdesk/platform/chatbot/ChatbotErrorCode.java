package com.ragdesk.platform.chatbot;

import com.ragdesk.platform.global.error.ErrorCode;
import org.springframework.http.HttpStatus;

public enum ChatbotErrorCode implements ErrorCode {

    INVALID_ORIGIN(HttpStatus.BAD_REQUEST, "허용 도메인 형식이 올바르지 않습니다."),
    REFUND_BLOCKED(HttpStatus.CONFLICT, "환불 진행 중에는 챗봇을 켤 수 없습니다."),
    // 방문자 질문 (#49, API-06-14): 같은 requestKey 재요청. 원문을 저장하지 않아 답변을 다시 보여 줄 수 없음
    QUESTION_ALREADY_PROCESSED(HttpStatus.CONFLICT, "이미 처리된 질문입니다."),
    QUESTION_IN_PROGRESS(HttpStatus.CONFLICT, "질문을 처리하고 있습니다. 잠시 후 다시 확인해 주세요.");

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
