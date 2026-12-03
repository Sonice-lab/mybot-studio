package com.ragdesk.platform.global.external.payment;

// PG가 알려 준 환불 결과
public record PgRefund(String paymentId, PgStatus status, long amount) {
}
