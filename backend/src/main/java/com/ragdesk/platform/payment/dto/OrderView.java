package com.ragdesk.platform.payment.dto;

import java.time.Instant;

public record OrderView(
    String id,
    String botId,
    String quoteId,
    String kind,
    long amount,
    String currency,
    String pgPaymentId,
    String status,
    Instant expiresAt,
    Integer tokenQuantity,
    String paymentId,
    PgCheckout pgCheckout
) {
    public record PgCheckout(String storeId, String channelKey) {
    }
}
