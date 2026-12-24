package com.ragdesk.platform.knowledge.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// API-05-07 검수 질문. 길이 제한은 방문자 질문(500자)과 같게
public record InspectionQuestionRequest(
    @NotBlank(message = "질문을 입력해 주세요.")
    @Size(max = 500, message = "질문은 500 자 이하로 입력해 주세요.")
    String question
) {}
