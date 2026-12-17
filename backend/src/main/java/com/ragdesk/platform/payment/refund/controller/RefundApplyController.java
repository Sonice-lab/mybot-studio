package com.ragdesk.platform.payment.refund.controller;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.payment.refund.dto.RefundApplyRequest;
import com.ragdesk.platform.payment.refund.dto.RefundView;
import com.ragdesk.platform.payment.refund.service.RefundApplyService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

// 고객 환불 신청 (#31, API-07-01)
@RestController
public class RefundApplyController {

    private final RefundApplyService applyService;

    public RefundApplyController(RefundApplyService applyService) {
        this.applyService = applyService;
    }

    @PostMapping("/api/v1/payments/{paymentId}/refund-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<RefundView> apply(@AuthenticationPrincipal LoginUser loginUser,
                                         @PathVariable(name = "paymentId") Long paymentId,
                                         @Valid @RequestBody RefundApplyRequest request) {
        return ApiResponse.of(applyService.apply(loginUser, paymentId, request.reason()));
    }
}
