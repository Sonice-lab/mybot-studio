package com.ragdesk.platform.chatbot.widget;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// API-06-13 요청. parentOrigin: 위젯을 붙인 사이트 주소
// 위젯 화면이 loader.js의 init 메시지에서 event.origin(브라우저가 채움)을 꺼내 보냄
public record WidgetSessionRequest(
    @NotBlank @Size(max = 255) String parentOrigin   // 비었거나 너무 길면 400 (VALIDATION_FAILED)
) {}
