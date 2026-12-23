package com.ragdesk.platform.application.controller;

import com.ragdesk.platform.application.dto.ImpossibleRequest;
import com.ragdesk.platform.application.dto.ImpossibleView;
import com.ragdesk.platform.application.dto.JobView;
import com.ragdesk.platform.application.service.ImpossibleJudgementService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 제작 불가 판정·철회 (#80, F-GEN-011). 운영자만(O*), 서비스에서 활성 운영자·담당 확인
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/production-jobs")
public class ImpossibleController {

    private final ImpossibleJudgementService impossibleJudgementService;

    // API-05-09: 판정 → 작업 IMPOSSIBLE + 환불 요청 1건 자동 등록 (PG 환불은 운영자 환불 승인 뒤)
    @PostMapping("/{jobId}/impossible")
    public ApiResponse<ImpossibleView> judge(@AuthenticationPrincipal LoginUser loginUser,
                                             @PathVariable("jobId") Long jobId,
                                             @Valid @RequestBody ImpossibleRequest request) {
        return ApiResponse.of(impossibleJudgementService.judge(loginUser, jobId, request.reason()));
    }

    // API-05-10: PG 시작 전에만 철회 → 환불 요청 종료 + 판정 전 상태로 재개
    @PostMapping("/{jobId}/impossible-withdrawal")
    public ApiResponse<JobView> withdraw(@AuthenticationPrincipal LoginUser loginUser,
                                         @PathVariable("jobId") Long jobId,
                                         @Valid @RequestBody ImpossibleRequest request) {
        return ApiResponse.of(impossibleJudgementService.withdraw(loginUser, jobId, request.reason()));
    }
}
