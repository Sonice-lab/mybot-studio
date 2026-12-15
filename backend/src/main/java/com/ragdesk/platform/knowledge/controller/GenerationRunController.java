package com.ragdesk.platform.knowledge.controller;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.knowledge.dto.GenerationRunView;
import com.ragdesk.platform.knowledge.service.GenerationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

// 생성 실행 목록 (#42, API-05-01). 운영자 전용: 운영자 확인을 커서 검사보다 먼저
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1")
public class GenerationRunController {

    private final AccountService accountService;
    private final GenerationService generationService;

    // cursor 없으면 첫 페이지
    @GetMapping("/production-jobs/{jobId}/generation-runs")
    public ApiResponse<CursorPage<GenerationRunView>> list(@AuthenticationPrincipal LoginUser loginUser,
                                                           @PathVariable("jobId") Long jobId,
                                                           @RequestParam(name = "cursor", required = false) String cursor) {
        accountService.requireActiveAdmin(loginUser);
        return ApiResponse.of(generationService.getRuns(jobId, cursor));
    }

    // API-05-02 생성 재시도 (#45). 등록만 하고 202, 생성은 백그라운드 → 끝나면 자동 테스트
    // shortcut: 요청 body(chunkSize·chunkOverlap)는 P1 #82. 지금은 같은 설정으로만
    @PostMapping("/production-jobs/{jobId}/generation-retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<GenerationRunView> retry(@AuthenticationPrincipal LoginUser loginUser,
                                                @PathVariable("jobId") Long jobId) {
        accountService.requireActiveAdmin(loginUser);
        return ApiResponse.of(generationService.retryGeneration(loginUser, jobId));
    }
}
