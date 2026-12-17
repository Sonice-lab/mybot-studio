package com.ragdesk.platform.payment.controller;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.payment.dto.PaymentView;
import com.ragdesk.platform.payment.service.PaymentViewService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/payments")
public class PaymentQueryController {

    private final PaymentViewService paymentViewService;

    @GetMapping
    public ApiResponse<CursorPage<PaymentView>> listPayments(
        @AuthenticationPrincipal LoginUser actor,
        @RequestParam(name = "cursor", required = false) String cursor,
        @RequestParam(name = "limit", required = false) Integer limit
    ) {
        return ApiResponse.of(paymentViewService.listPayments(actor, cursor, limit));
    }

    @GetMapping("/{paymentId}")
    public ApiResponse<PaymentView> getPayment(
        @AuthenticationPrincipal LoginUser actor,
        @PathVariable("paymentId") Long paymentId
    ) {
        return ApiResponse.of(paymentViewService.getPayment(actor, paymentId));
    }
}
