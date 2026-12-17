package com.ragdesk.platform.token.controller;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.payment.dto.OrderView;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.service.PaymentOrderViewService;
import com.ragdesk.platform.payment.service.TokenPaymentOrderService;
import com.ragdesk.platform.token.dto.TokenOrderRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 충전 주문 생성 (#28, API-04-03)
// 챗봇 잠금·소유권(남의 챗봇 404)·발급 완료·환불 차단·상품 가격 확인은 결제 모듈 계약(#38)이 함
// 여기서는 주소와 응답 모양(OrderView, C06과 같음)만 맞춤
@RestController
@RequestMapping("/api/v1/bots/{botId}")
public class TokenOrderController {

    private final TokenPaymentOrderService orderService;
    private final PaymentOrderViewService orderViewService;

    public TokenOrderController(TokenPaymentOrderService orderService,
                                PaymentOrderViewService orderViewService) {
        this.orderService = orderService;
        this.orderViewService = orderViewService;
    }

    @PostMapping("/token-orders")
    public ResponseEntity<ApiResponse<OrderView>> create(@AuthenticationPrincipal LoginUser loginUser,
                                                         @PathVariable(name = "botId") Long botId,
                                                         @Valid @RequestBody TokenOrderRequest request) {
        PaymentOrder order = orderService.createOrder(loginUser, botId, request.productCode());
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.of(orderViewService.createdOrder(order)));
    }
}
