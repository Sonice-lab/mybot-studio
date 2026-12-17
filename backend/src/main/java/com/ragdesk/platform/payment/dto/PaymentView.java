package com.ragdesk.platform.payment.dto;

import java.time.Instant;

public record PaymentView(
    String id,
    String orderId,
    String botId,
    String kind,
    String productName,
    long amount,
    String currency,
    Instant paidAt,
    String status,
    long refundedAmount,
    boolean refundEligible,
    String refundIneligibleReason
) {}
