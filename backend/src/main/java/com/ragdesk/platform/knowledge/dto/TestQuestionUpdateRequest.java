package com.ragdesk.platform.knowledge.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record TestQuestionUpdateRequest(
    @NotNull @Valid List<TestQuestionRequest> questions
    ) {
}
