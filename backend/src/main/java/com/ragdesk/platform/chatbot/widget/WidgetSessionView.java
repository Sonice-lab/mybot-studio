package com.ragdesk.platform.chatbot.widget;

import com.ragdesk.platform.chatbot.dto.PublicSettings;

import java.time.Instant;

// API-06-13 응답. token은 위젯이 메모리에만 보관하고 질문 때 Authorization 헤더로 보냄 (쿠키 X)
public record WidgetSessionView(String token, Instant expiresAt, PublicSettings publicSettings) {

    // 로그·디버거에 토큰 원문이 찍히지 않게
    @Override
    public String toString() {
        return "WidgetSessionView[token=***, expiresAt=" + expiresAt + "]";
    }
}
