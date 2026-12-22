package com.ragdesk.platform.payment.refund.controller;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.payment.refund.dto.RefundItemView;
import com.ragdesk.platform.payment.refund.service.RefundRetryService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

// 환불 항목 단위 동작 (#69). 대조(API-07-07)는 다음 PR
@RestController
@RequestMapping("/api/v1/refund-items")
public class RefundItemController {

    private final RefundRetryService retryService;

    public RefundItemController(RefundRetryService retryService) {
        this.retryService = retryService;
    }

    // API-07-08. 확정 실패 항목만 다시 PG 환불 (운영자). PG 결과까지 반영한 항목을 돌려줌
    @PostMapping("/{itemId}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<RefundItemView> retry(@AuthenticationPrincipal LoginUser loginUser,
                                             @PathVariable(name = "itemId") Long itemId) {
        return ApiResponse.of(retryService.retry(loginUser, itemId));
    }
}
