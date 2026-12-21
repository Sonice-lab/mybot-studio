package com.ragdesk.platform.chatbot.dto;

import jakarta.validation.constraints.Size;

// 표시 설정 수정 요청 (API-06-08, #83). PATCH라 보낸 항목만 바꾼다 (null = 그대로).
// 빈 문자열은 문의처(contactText·contactUrl)에서만 "지우기"로 쓸 수 있고, 둘 다 지우면 400.
// 길이 상한은 bot_settings 컬럼 길이와 같게 맞춤. 색상 형식·URL 형식은 서비스에서 검사
public record BotSettingsRequest(
    @Size(max = 200) String siteName,
    @Size(max = 500) String contactText,
    @Size(max = 2048) String contactUrl,
    @Size(max = 100) String botName,
    @Size(max = 16) String color,
    @Size(max = 500) String welcome
) {}
