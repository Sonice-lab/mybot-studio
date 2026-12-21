package com.ragdesk.platform.chatbot.widget;

import com.ragdesk.platform.global.error.ErrorCode;
import org.springframework.http.HttpStatus;

// 위젯 전용 오류 코드 (API 명세 15장). 공통 코드(UNAUTHENTICATED 등)는 CommonErrorCode 사용
public enum WidgetErrorCode implements ErrorCode {

    WIDGET_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "위젯 연결 시간이 지났습니다. 다시 연결해 주세요."),
    ORIGIN_NOT_ALLOWED(HttpStatus.FORBIDDEN, "이 사이트에서는 챗봇을 사용할 수 없습니다."),
    // 동시 AI 처리 한도 초과 (#68, BR-BOT-02). 예약·기록 전이라 차감·집계 없음
    AI_CONCURRENCY_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "지금 질문이 많습니다. 잠시 후 다시 시도해 주세요."),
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
