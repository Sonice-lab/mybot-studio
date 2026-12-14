package com.ragdesk.platform.knowledge.controller;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.knowledge.dto.ApprovalRequest;
import com.ragdesk.platform.knowledge.dto.ApprovalView;
import com.ragdesk.platform.knowledge.dto.InspectionAnswerView;
import com.ragdesk.platform.knowledge.dto.InspectionQuestionRequest;
import com.ragdesk.platform.knowledge.service.ApprovalService;
import com.ragdesk.platform.knowledge.service.InspectionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

// 검수·최초 승인 (#46). 담당 운영자만(O*)
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1")
public class InspectionController {

    private final AccountService accountService;
    private final InspectionService inspectionService;
    private final ApprovalService approvalService;

    // API-05-07 검수 질문: 실제 답변 + 출처(운영자 전용)
    @PostMapping("/production-jobs/{jobId}/inspection-questions")
    public ApiResponse<InspectionAnswerView> ask(@AuthenticationPrincipal LoginUser loginUser,
                                                 @PathVariable("jobId") Long jobId,
                                                 @Valid @RequestBody InspectionQuestionRequest request) {
        accountService.requireActiveAdmin(loginUser);
        return ApiResponse.of(inspectionService.ask(loginUser, jobId, request.question()));
    }

    // API-05-08 최초 승인: 실제 검수 확인 체크 필수. 챗봇 켜기 + 기본 토큰 100개
    @PostMapping("/production-jobs/{jobId}/approve")
    public ApiResponse<ApprovalView> approve(@AuthenticationPrincipal LoginUser loginUser,
                                             @PathVariable("jobId") Long jobId,
                                             @Valid @RequestBody ApprovalRequest request) {
        accountService.requireActiveAdmin(loginUser);
        return ApiResponse.of(approvalService.approve(loginUser, jobId));
    }
}
