package com.ragdesk.platform.chatbot.widget;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// API-06-13 요청. parentOrigin: 위젯을 붙인 사이트 주소 (loader.js가 location.origin으로 채움)
public record WidgetSessionRequest(
    @NotBlank @Size(max = 255) String parentOrigin   // 비었거나 너무 길면 400 (VALIDATION_FAILED)
) {}
