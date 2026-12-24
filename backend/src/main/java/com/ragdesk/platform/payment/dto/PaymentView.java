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
    String refundIneligibleReason,
    String refundRequestId // 환불 상세(C12) 링크용. 취소·철회를 뺀 가장 최근 환불 요청(제작비 환불로 막힌 충전 결제는 그 환불), 없으면 null (#69)
) {}
