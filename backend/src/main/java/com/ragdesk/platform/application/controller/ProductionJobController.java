package com.ragdesk.platform.application.controller;

import com.ragdesk.platform.application.dto.JobView;
import com.ragdesk.platform.application.error.InitialJobExistsException;
import com.ragdesk.platform.application.service.ProductionJobService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.RequestIdFilter;
import com.ragdesk.platform.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/production-jobs")
public class ProductionJobController {

    private final ProductionJobService productionJobService;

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
