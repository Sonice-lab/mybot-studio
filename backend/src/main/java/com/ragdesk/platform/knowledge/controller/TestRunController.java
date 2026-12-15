package com.ragdesk.platform.knowledge.controller;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.knowledge.dto.TestRunView;
import com.ragdesk.platform.knowledge.entity.TestRunStatus;
import com.ragdesk.platform.knowledge.service.AutoTestService;
import com.ragdesk.platform.knowledge.service.AutoTestTx.Started;
import com.ragdesk.platform.knowledge.service.TestRunQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

// 자동 테스트 (#45). 조회는 운영자 누구나(O), 재테스트는 담당 운영자만(O*)
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1")
public class TestRunController {

    private final AccountService accountService;
    private final TestRunQueryService testRunQueryService;
    private final AutoTestService autoTestService;

    // 재테스트 응답 (API-05-06)
    public record TestRunStartedView(String runId, TestRunStatus status) {}

    // API-05-03 작업의 실행 목록. cursor 없으면 첫 페이지
    @GetMapping("/production-jobs/{jobId}/test-runs")
    public ApiResponse<CursorPage<TestRunView>> list(@AuthenticationPrincipal LoginUser loginUser,
                                                     @PathVariable("jobId") Long jobId,
                                                     @RequestParam(name = "cursor", required = false) String cursor) {
        accountService.requireActiveAdmin(loginUser);
        return ApiResponse.of(testRunQueryService.list(jobId, cursor));
    }

    // API-05-04 실행 1건 + 질문별 결과
    @GetMapping("/test-runs/{runId}")
    public ApiResponse<TestRunView> detail(@AuthenticationPrincipal LoginUser loginUser,
                                           @PathVariable("runId") Long runId) {
        accountService.requireActiveAdmin(loginUser);
        return ApiResponse.of(testRunQueryService.detail(runId));
    }

    // API-05-06 재테스트. 실행만 만들고 202로 바로 응답, 채점은 백그라운드
    @PostMapping("/production-jobs/{jobId}/test-runs")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<TestRunStartedView> retest(@AuthenticationPrincipal LoginUser loginUser,
                                                  @PathVariable("jobId") Long jobId) {
        accountService.requireActiveAdmin(loginUser);
        Started started = autoTestService.retest(loginUser, jobId);
        return ApiResponse.of(new TestRunStartedView(String.valueOf(started.testRunId()), TestRunStatus.RUNNING));
    }
}
