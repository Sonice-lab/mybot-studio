package com.ragdesk.platform.token.service;

import java.util.Locale;

// 충전 상품 (API-04-02 products 항목). amount: 원 단위 정수 (KRW는 소수 없음)
public record TokenProduct(String code, int quantity, long amount, String currency) {

    // 결제 주문의 상품명 스냅샷용 (payment_orders.product_name, 결제 조회 productName)
    // 수량에서 만들어 설정의 수량과 어긋날 일이 없음. API-04-02 응답에는 넣지 않음 (명세 필드 아님)
    public String productName() {
        return String.format(Locale.ROOT, "토큰 %,d개", quantity);
    }
}
