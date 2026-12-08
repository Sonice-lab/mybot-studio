package com.ragdesk.platform.knowledge.controller;


import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.knowledge.dto.TestQuestionUpdateRequest;
import com.ragdesk.platform.knowledge.dto.TestQuestionView;
import com.ragdesk.platform.knowledge.service.TestQuestionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1")
public class TestQuestionController {

    private final AccountService accountService;
    private final TestQuestionService testQuestionService;

    @PutMapping("/submissions/{submissionId}/test-questions")
    public ApiResponse<CursorPage<TestQuestionView>> updateQuestions(@AuthenticationPrincipal LoginUser loginUser,
                                                                     @PathVariable("submissionId") Long submissionId,
                                                                     @Valid @RequestBody TestQuestionUpdateRequest request) {
        accountService.requireActiveAdmin(loginUser);
        return ApiResponse.of(CursorPage.of(testQuestionService.editByAdmin(loginUser, submissionId, request.questions())));
    }
}
