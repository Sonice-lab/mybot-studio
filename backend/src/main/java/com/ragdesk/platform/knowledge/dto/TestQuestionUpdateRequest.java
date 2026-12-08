package com.ragdesk.platform.knowledge.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record TestQuestionUpdateRequest(
    @NotNull @Valid List<@NotNull TestQuestionRequest> questions   // 목록 자체·목록 안 null 모두 400
    ) {
}
