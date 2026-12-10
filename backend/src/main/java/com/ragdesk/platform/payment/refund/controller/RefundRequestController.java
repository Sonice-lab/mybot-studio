package com.ragdesk.platform.payment.refund.controller;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.payment.refund.dto.RefundView;
import com.ragdesk.platform.payment.refund.dto.RejectRefundRequest;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.payment.refund.service.RefundRequestService;
import com.ragdesk.platform.payment.refund.service.RefundReviewService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

// 환불 요청 API (#31). 권한·소유권은 서비스에서 확인
@RestController
@RequestMapping("/api/v1/refund-requests")
public class RefundRequestController {

    private final RefundRequestService requestService;
    private final RefundReviewService reviewService;

    public RefundRequestController(RefundRequestService requestService, RefundReviewService reviewService) {
        this.requestService = requestService;
        this.reviewService = reviewService;
    }

    // API-07-02. cursor 없으면 첫 페이지, status·kind는 선택
    @GetMapping
    public ApiResponse<CursorPage<RefundView>> list(@AuthenticationPrincipal LoginUser loginUser,
                                                    @RequestParam(name = "cursor", required = false) String cursor,
                                                    @RequestParam(name = "status", required = false) RefundStatus status,
                                                    @RequestParam(name = "kind", required = false) RefundKind kind) {
        return ApiResponse.of(requestService.list(loginUser, cursor, status, kind));
    }

    // API-07-03. 고객·운영자 공용, 보는 사람에 따라 allowedActions가 다름
    @GetMapping("/{refundId}")
    public ApiResponse<RefundView> get(@AuthenticationPrincipal LoginUser loginUser,
                                       @PathVariable(name = "refundId") Long refundId) {
        return ApiResponse.of(requestService.get(loginUser, refundId));
    }

    // API-07-04. 고객만, 요청 본문 없음
    @PostMapping("/{refundId}/cancel")
    public ApiResponse<RefundView> cancel(@AuthenticationPrincipal LoginUser loginUser,
                                          @PathVariable(name = "refundId") Long refundId) {
        return ApiResponse.of(requestService.cancel(loginUser, refundId));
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
