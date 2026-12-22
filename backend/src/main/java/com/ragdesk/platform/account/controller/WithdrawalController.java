package com.ragdesk.platform.account.controller;

import com.ragdesk.platform.account.dto.WithdrawalEligibilityView;
import com.ragdesk.platform.account.service.WithdrawalEligibilityService;
import com.ragdesk.platform.account.auth.RefreshCookies;
import com.ragdesk.platform.account.dto.WithdrawalRequest;
import com.ragdesk.platform.account.service.WithdrawalService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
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
    private final WithdrawalService withdrawalService;
    private final RefreshCookies refreshCookies;

    public WithdrawalController(WithdrawalEligibilityService eligibilityService,
                                WithdrawalService withdrawalService, RefreshCookies refreshCookies) {
        this.eligibilityService = eligibilityService;
        this.withdrawalService = withdrawalService;
        this.refreshCookies = refreshCookies;
    }

    // API-02-09. 완료 204 (Refresh 쿠키 삭제), 막는 조건이 남으면 신청만 접수하고 409 WITHDRAWAL_BLOCKED
    @PostMapping("/withdrawal")
    public ResponseEntity<Void> withdraw(@AuthenticationPrincipal LoginUser loginUser,
                                         @Valid @RequestBody WithdrawalRequest request) {
        withdrawalService.withdraw(loginUser);
        return ResponseEntity.noContent()
            .header(HttpHeaders.SET_COOKIE, refreshCookies.expire().toString())
            .build();
    }

    @GetMapping("/withdrawal-eligibility")
    public ApiResponse<WithdrawalEligibilityView> eligibility(@AuthenticationPrincipal LoginUser loginUser) {
        return ApiResponse.of(eligibilityService.check(loginUser));
    }
}
