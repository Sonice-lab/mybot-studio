package com.ragdesk.platform.application.dto;

import jakarta.validation.constraints.NotBlank;

public record RevisionRequest(
    @NotBlank(message = "보완 요청 사유를 입력해 주세요.")
    String reason
) {}
