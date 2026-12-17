package com.ragdesk.platform.payment.repository;

import java.time.Instant;

/**
 * 결제와 주문 스냅샷에서 읽은 조회 결과.
 * createdAt은 목록 커서의 위치를 계산하는 데 사용한다.
 */
public record PaymentQueryRow(
    Long id,
    Long orderId,
    Long botId,
    String kind,
    String productName,
    long amount,
    String currency,
    Instant paidAt,
    String status,
    long refundedAmount,
    Instant createdAt
) {}
