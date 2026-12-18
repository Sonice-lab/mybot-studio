package com.ragdesk.platform.account.controller;

import com.ragdesk.platform.account.dto.WithdrawalEligibilityView;
import com.ragdesk.platform.account.service.WithdrawalEligibilityService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 회원 탈퇴 API (#70, API-02-08·09). MeController와 나눈 이유: 생성자 의존이 늘면 MeControllerTest(@WebMvcTest)가 깨짐
@RestController
@RequestMapping("/api/v1/me")
public class WithdrawalController {

    private final WithdrawalEligibilityService eligibilityService;

    public WithdrawalController(WithdrawalEligibilityService eligibilityService) {
        this.eligibilityService = eligibilityService;
    }

    @GetMapping("/withdrawal-eligibility")
    public ApiResponse<WithdrawalEligibilityView> eligibility(@AuthenticationPrincipal LoginUser loginUser) {
        return ApiResponse.of(eligibilityService.check(loginUser));
    }
}
