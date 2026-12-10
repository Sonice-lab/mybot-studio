package com.ragdesk.platform.payment.refund.controller;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.payment.refund.dto.RefundView;
import com.ragdesk.platform.payment.refund.dto.RejectRefundRequest;
import com.ragdesk.platform.payment.refund.service.RefundReviewService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

// 환불 요청 API (#31). 승인·반려는 운영자만 (서비스에서 확인)
@RestController
@RequestMapping("/api/v1/refund-requests")
public class RefundRequestController {

    private final RefundReviewService reviewService;

    public RefundRequestController(RefundReviewService reviewService) {
        this.reviewService = reviewService;
    }

    // API-07-05. 202: 승인만 기록, 실행은 별도
    @PostMapping("/{refundId}/approve")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<RefundView> approve(@AuthenticationPrincipal LoginUser loginUser,
                                           @PathVariable(name = "refundId") Long refundId) {
        return ApiResponse.of(reviewService.approve(loginUser, refundId));
    }

    // API-07-06
    @PostMapping("/{refundId}/reject")
    public ApiResponse<RefundView> reject(@AuthenticationPrincipal LoginUser loginUser,
                                          @PathVariable(name = "refundId") Long refundId,
                                          @Valid @RequestBody RejectRefundRequest request) {
        return ApiResponse.of(reviewService.reject(loginUser, refundId, request.reason()));
    }
}
