package com.ragdesk.platform.application.controller;

import com.ragdesk.platform.application.dto.JobView;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.error.InitialJobExistsException;
import com.ragdesk.platform.application.service.ProductionJobQueryService;
import com.ragdesk.platform.application.service.ProductionJobService;
import com.ragdesk.platform.application.service.SubmissionFacade;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.RequestIdFilter;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.global.response.CursorPage;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/production-jobs")
public class ProductionJobController {

    private final ProductionJobService productionJobService;
    private final ProductionJobQueryService productionJobQueryService;
    private final SubmissionFacade submissionFacade;

    @PostMapping("/{jobId}/submission-request")
    public ApiResponse<JobView> requestSubmission(
        @AuthenticationPrincipal LoginUser loginUser,
        @PathVariable("jobId") Long jobId
    ) {
        return ApiResponse.of(submissionFacade.requestSubmission(loginUser, jobId));
    }

    @GetMapping
    public ApiResponse<CursorPage<JobView>> list(
        @AuthenticationPrincipal LoginUser loginUser,
        @RequestParam(name = "status", required = false) ProductionJobStatus status,
        @RequestParam(name = "kind", required = false) String kind,
        @RequestParam(name = "cursor", required = false) String cursor,
        @RequestParam(name = "limit", required = false) Integer limit
    ) {
        return ApiResponse.of(
            productionJobQueryService.listCustomerJobs(loginUser, status, kind, cursor, limit)
        );
    }

    @PostMapping
    public ResponseEntity<ApiResponse<JobView>> apply(
        @AuthenticationPrincipal LoginUser loginUser
    ) {
        JobView job = productionJobService.apply(loginUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(job));
    }

    @ExceptionHandler(InitialJobExistsException.class)
    public ResponseEntity<InitialJobConflictResponse> handleInitialJobExists(
        InitialJobExistsException exception
    ) {
        InitialJobConflictResponse response = new InitialJobConflictResponse(
            exception.errorCode().name(),
            exception.errorCode().message(),
            MDC.get(RequestIdFilter.MDC_KEY),
            new InitialJobConflictDetail(exception.jobId(), exception.roomId())
        );

        return ResponseEntity.status(exception.errorCode().status()).body(response);
    }

    public record InitialJobConflictResponse(
        String code,
        String message,
        String requestId,
        InitialJobConflictDetail detail
    ) {
    }

    public record InitialJobConflictDetail(String jobId, String roomId) {
    }
}
