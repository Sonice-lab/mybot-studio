package com.ragdesk.platform.statistics.controller;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.statistics.dto.PendingDashboardView;
import com.ragdesk.platform.statistics.service.AdminDashboardQueryService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 운영자 대시보드 (#32). 운영자만: 고객 403, 비활성 운영자도 거절 (AccountService 계약)
@RestController
@RequestMapping("/api/v1/admin/dashboard")
public class AdminDashboardController {

    private final AccountService accountService;
    private final AdminDashboardQueryService queryService;

    public AdminDashboardController(AccountService accountService, AdminDashboardQueryService queryService) {
        this.accountService = accountService;
        this.queryService = queryService;
    }

    // API-09-06
    @GetMapping("/pending")
    public ApiResponse<PendingDashboardView> pending(@AuthenticationPrincipal LoginUser loginUser) {
        accountService.requireActiveAdmin(loginUser);
        return ApiResponse.of(queryService.getPending());
    }
}
