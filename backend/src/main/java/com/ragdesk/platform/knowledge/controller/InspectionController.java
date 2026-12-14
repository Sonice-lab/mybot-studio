package com.ragdesk.platform.knowledge.controller;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.knowledge.dto.InspectionAnswerView;
import com.ragdesk.platform.knowledge.dto.InspectionQuestionRequest;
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

    // API-05-07 검수 질문: 실제 답변 + 출처(운영자 전용)
    @PostMapping("/production-jobs/{jobId}/inspection-questions")
    public ApiResponse<InspectionAnswerView> ask(@AuthenticationPrincipal LoginUser loginUser,
                                                 @PathVariable("jobId") Long jobId,
                                                 @Valid @RequestBody InspectionQuestionRequest request) {
        accountService.requireActiveAdmin(loginUser);
        return ApiResponse.of(inspectionService.ask(loginUser, jobId, request.question()));
    }
}
