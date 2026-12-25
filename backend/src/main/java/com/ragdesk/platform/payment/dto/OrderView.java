package com.ragdesk.platform.payment.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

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
    PgCheckout pgCheckout,
    String productionJobId,
    @JsonInclude(JsonInclude.Include.NON_NULL) String customerId,
    @JsonInclude(JsonInclude.Include.NON_NULL) String customerName
) {
    public record PgCheckout(String storeId, String channelKey) {
    }
}
