package com.ragdesk.platform.payment.controller;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.payment.dto.OrderView;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.service.PaymentOrderService;
import com.ragdesk.platform.payment.service.PaymentOrderViewService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import com.ragdesk.platform.payment.service.PaymentReconcileFacade;
import com.ragdesk.platform.payment.service.PaymentReconcileFacade.ConfirmResult;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1")
public class PaymentOrderController {

    private final PaymentOrderService orderService;
    private final PaymentOrderViewService orderViewService;
    private final PaymentReconcileFacade reconcileFacade;

    @PostMapping("/quotes/{quoteId}/payment-orders")
    public ResponseEntity<ApiResponse<OrderView>> createQuoteOrder(
        @AuthenticationPrincipal LoginUser actor,
        @PathVariable("quoteId") Long quoteId,
        @RequestBody JsonNode request
    ) {
        if (!request.isObject() || request.size() != 0) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        PaymentOrder order = orderService.createQuoteOrder(actor, quoteId);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.of(orderViewService.createdOrder(order)));
    }

    @GetMapping("/payment-orders/{orderId}")
    public ApiResponse<OrderView> getOrder(
        @AuthenticationPrincipal LoginUser actor,
        @PathVariable("orderId") Long orderId
    ) {
        return ApiResponse.of(orderViewService.getOrder(actor, orderId));
    }

    @PostMapping("/payment-orders/{orderId}/confirm")
    public ResponseEntity<ApiResponse<OrderView>> confirm(
        @AuthenticationPrincipal LoginUser actor,
        @PathVariable("orderId") Long orderId,
        @RequestBody JsonNode request
    ) {
        if (!request.isObject()) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        JsonNode token = request.get("paymentToken");
        if (request.size() > (token == null ? 0 : 1)
            || (token != null && !token.isNull() && !token.isTextual())) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        String paymentToken = token == null || token.isNull() ? null : token.asText();
        ConfirmResult result = reconcileFacade.confirm(actor, orderId, paymentToken);
        HttpStatus status = result.pending() ? HttpStatus.ACCEPTED : HttpStatus.OK;
        return ResponseEntity.status(status).body(ApiResponse.of(result.order()));
    }
}
