package com.ragdesk.platform.payment.refund.dto;

import com.ragdesk.platform.payment.refund.entity.RefundExecutionStatus;

// API 명세 14장 RefundItemView (PG 시도 이력은 P1)
// retryable: 운영자가 지금 재시도할 수 있는 항목인지 (#69, API-07-08)
public record RefundItemView(String id, String paymentId, long amount, RefundExecutionStatus status,
                             boolean retryable) {}
