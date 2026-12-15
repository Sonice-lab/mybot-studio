package com.ragdesk.platform.application.controller;

import com.ragdesk.platform.application.dto.*;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.error.InitialJobExistsException;
import com.ragdesk.platform.application.service.ProductionJobQueryService;
import com.ragdesk.platform.application.service.ProductionJobService;
import com.ragdesk.platform.application.service.SubmissionFacade;
import com.ragdesk.platform.application.service.SubmissionQueryService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.error.RequestIdFilter;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.global.response.CursorPage;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/production-jobs")
public class ProductionJobController {

    private final ProductionJobService productionJobService;
    private final ProductionJobQueryService productionJobQueryService;
    private final SubmissionFacade submissionFacade;
    private final SubmissionQueryService submissionQueryService;

    @PostMapping("/{jobId}/submission-request")
    public ApiResponse<JobView> requestSubmission(
        @AuthenticationPrincipal LoginUser loginUser,
        @PathVariable("jobId") Long jobId
    ) {
        return ApiResponse.of(submissionFacade.requestSubmission(loginUser, jobId));
    }

    @PostMapping("/{jobId}/revision-request")
    public ApiResponse<JobView> requestRevision(
        @AuthenticationPrincipal LoginUser loginUser,
        @PathVariable("jobId") Long jobId,
        @Valid @RequestBody RevisionRequest request
    ) {
        return ApiResponse.of(
            submissionFacade.requestRevision(loginUser, jobId, request.reason())
        );
    }

    @PostMapping("/{jobId}/cancel")
    public ApiResponse<JobView> cancelJob(
        @AuthenticationPrincipal LoginUser loginUser,
        @PathVariable("jobId") Long jobId,
        @RequestBody(required = false) CancelJobRequest request
    ) {
        String reason = request == null ? null : request.reason();
        return ApiResponse.of(submissionFacade.cancelJob(loginUser, jobId, reason));
    }

    @PostMapping(
        path = "/{jobId}/submissions",
        consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public ResponseEntity<ApiResponse<SubmissionResult>> submit(
        @AuthenticationPrincipal LoginUser loginUser,
        @PathVariable("jobId") Long jobId,
        @RequestPart("file") List<MultipartFile> files,
        @Valid @RequestPart("metadata") SubmissionMetadata metadata
    ) {
        if (files.size() != 1) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        SubmissionResult result = submissionFacade.submit(
            loginUser, jobId, files.getFirst(), metadata
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(result));
    }

    @GetMapping("/{jobId}/submissions")
    public ApiResponse<CursorPage<SubmissionView>> listSubmissions(
        @AuthenticationPrincipal LoginUser loginUser,
        @PathVariable("jobId") Long jobId,
        @RequestParam(name = "cursor", required = false) String cursor,
        @RequestParam(name = "limit", required = false) Integer limit
    ) {
        return ApiResponse.of(
            submissionQueryService.list(loginUser, jobId, cursor, limit)
        );
    }

    @GetMapping
    public ApiResponse<CursorPage<?>> list(
        @AuthenticationPrincipal LoginUser loginUser,
        @RequestParam(name = "status", required = false) ProductionJobStatus status,
        @RequestParam(name = "kind", required = false) String kind,
        @RequestParam(name = "cursor", required = false) String cursor,
        @RequestParam(name = "limit", required = false) Integer limit
    ) {
        return ApiResponse.of(
            productionJobQueryService.listJobs(loginUser, status, kind, cursor, limit)
        );
    }

    @GetMapping("/{jobId}")
    public ApiResponse<JobDetail> getJob(
        @AuthenticationPrincipal LoginUser loginUser,
        @PathVariable("jobId") Long jobId
    ) {
        return ApiResponse.of(productionJobQueryService.getJob(loginUser, jobId));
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
