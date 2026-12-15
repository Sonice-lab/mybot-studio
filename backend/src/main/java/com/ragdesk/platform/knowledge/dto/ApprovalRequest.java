package com.ragdesk.platform.knowledge.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

// API-05-08 최초 승인. 운영자가 실제 검수를 했다고 체크해야 함 (자동 승인 없음)
// @AssertTrue는 null을 통과시켜서 @NotNull을 같이 둠
public record ApprovalRequest(
    @NotNull(message = "실제 검수 확인에 체크해 주세요.")
    @AssertTrue(message = "실제 검수 확인에 체크해 주세요.")
    Boolean manualInspectionConfirmed
) {}
