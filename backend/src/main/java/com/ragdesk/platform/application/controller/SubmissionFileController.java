package com.ragdesk.platform.application.controller;

import com.ragdesk.platform.application.dto.SubmissionFileView;
import com.ragdesk.platform.application.service.SubmissionQueryService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/submissions/{submissionId}/file")
public class SubmissionFileController {

    private final SubmissionQueryService submissionQueryService;

    @GetMapping
    public ResponseEntity<ApiResponse<SubmissionFileView>> issueFileUrl(
        @AuthenticationPrincipal LoginUser loginUser,
        @PathVariable("submissionId") Long submissionId
    ) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(ApiResponse.of(
                submissionQueryService.issueFileUrl(loginUser, submissionId)
            ));
    }

    @GetMapping("/content")
    public ResponseEntity<InputStreamResource> downloadLocalFile(
        @AuthenticationPrincipal LoginUser loginUser,
        @PathVariable("submissionId") Long submissionId,
        @RequestParam("expires") long expires,
        @RequestParam("sig") String signature
    ) {
        InputStreamResource resource = new InputStreamResource(
            submissionQueryService.openLocalFile(loginUser, submissionId, expires, signature)
        );

        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"submission.pdf\"")
            .header("X-Content-Type-Options", "nosniff")
            .contentType(MediaType.APPLICATION_PDF)
            .body(resource);
    }
}
