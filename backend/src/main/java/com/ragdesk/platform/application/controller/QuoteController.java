package com.ragdesk.platform.application.controller;

import com.ragdesk.platform.application.dto.JobDetail.QuoteView;
import com.ragdesk.platform.application.dto.QuoteOfferRequest;
import com.ragdesk.platform.application.service.QuoteService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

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
}
