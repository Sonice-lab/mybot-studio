package com.ragdesk.platform.chatbot.dto;

import jakarta.validation.constraints.NotBlank;

public record OriginRequest(
    @NotBlank String origin   // 빈 값이면 400 (VALIDATION_FAILED)
) {}
