package com.ragdesk.platform.chatbot.widget;

import com.ragdesk.platform.global.error.ErrorCode;
import org.springframework.http.HttpStatus;

// 위젯 전용 오류 코드 (API 명세 15장). 공통 코드(UNAUTHENTICATED 등)는 CommonErrorCode 사용
public enum WidgetErrorCode implements ErrorCode {

    WIDGET_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "위젯 연결 시간이 지났습니다. 다시 연결해 주세요."),
    ORIGIN_NOT_ALLOWED(HttpStatus.FORBIDDEN, "이 사이트에서는 챗봇을 사용할 수 없습니다."),
    BOT_UNAVAILABLE(HttpStatus.CONFLICT, "지금은 챗봇을 사용할 수 없습니다.");

    private final HttpStatus status;
    private final String message;

    WidgetErrorCode(HttpStatus status, String message) {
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
