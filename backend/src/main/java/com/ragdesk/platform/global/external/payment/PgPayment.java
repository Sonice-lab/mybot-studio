package com.ragdesk.platform.global.external.payment;

// PG가 알려 준 결제 결과. 주문 금액·통화와 일치하는지는 payment 모듈이 비교함
public record PgPayment(String paymentId, PgStatus status, long amount, String currency) {
}
