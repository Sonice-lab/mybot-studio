package com.ragdesk.platform.application.controller;

import com.ragdesk.platform.application.dto.JobDetail.QuoteView;
import com.ragdesk.platform.application.dto.QuoteOfferRequest;
import com.ragdesk.platform.application.service.QuoteService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.global.response.CursorPage;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1")
public class QuoteController {

    private final QuoteService quoteService;

    @PostMapping("/production-jobs/{jobId}/quotes")
    public ResponseEntity<ApiResponse<QuoteView>> offer(
        @AuthenticationPrincipal LoginUser loginUser,
        @PathVariable("jobId") Long jobId,
        @Valid @RequestBody QuoteOfferRequest request
    ) {
        QuoteView quote = quoteService.offer(
            loginUser,
            jobId,
            request.submissionIdAsLong(),
            request.amountInWon(),
            request.reason()
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(quote));
    }

    @GetMapping("/production-jobs/{jobId}/quotes")
    public ApiResponse<CursorPage<QuoteView>> listHistory(
        @AuthenticationPrincipal LoginUser loginUser,
        @PathVariable("jobId") Long jobId
    ) {
        return ApiResponse.of(
            CursorPage.of(quoteService.listHistory(loginUser, jobId))
        );
    }
}
