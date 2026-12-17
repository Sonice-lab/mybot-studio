package com.ragdesk.platform.token.dto;

import jakarta.validation.constraints.NotBlank;

// 충전 주문 요청 (#28, API-04-03). 가격·수량은 서버 상품 설정에서 정하므로 상품 코드만 받음
public record TokenOrderRequest(@NotBlank String productCode) {
}
