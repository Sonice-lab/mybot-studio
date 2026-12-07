package com.ragdesk.platform.chatbot.dto;

import jakarta.validation.constraints.NotNull;

public record ActivationRequest(
    @NotNull Boolean active
) {}
