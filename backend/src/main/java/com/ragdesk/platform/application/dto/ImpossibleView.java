package com.ragdesk.platform.application.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

// API-05-09 응답 (#80): 판정 뒤 작업 정보 + 자동 등록된 환불 요청 ID (ID는 JSON 문자열)
public record ImpossibleView(
    @JsonUnwrapped JobView job,
    String refundRequestId
) {}
