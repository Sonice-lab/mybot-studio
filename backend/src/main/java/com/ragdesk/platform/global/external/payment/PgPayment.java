package com.ragdesk.platform.global.external.payment;

import java.time.Instant;

public record PgPayment(
    String paymentId,
    PgStatus status,
    long amount,
    String currency,
    String pgTransactionId,
    Instant paidAt
) {
    public PgPayment(String paymentId, PgStatus status, long amount, String currency) {
        this(paymentId, status, amount, currency, null, null);
    }
}
