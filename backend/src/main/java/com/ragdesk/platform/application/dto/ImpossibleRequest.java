package com.ragdesk.platform.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// API-05-09 제작 불가 판정, API-05-10 판정 철회 공통 요청 (#80). 사유는 운영자만 보고 고객에게는 나가지 않음
public record ImpossibleRequest(
    @NotBlank(message = "사유를 입력해 주세요.")
    @Size(max = 500, message = "사유는 500 자 이내로 입력해 주세요.")
    String reason
) {}
