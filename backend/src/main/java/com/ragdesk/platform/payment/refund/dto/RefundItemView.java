package com.ragdesk.platform.payment.refund.dto;

import com.ragdesk.platform.payment.refund.entity.RefundExecutionStatus;

// API 명세 14장 RefundItemView (PG 시도 이력은 P1)
public record RefundItemView(String id, String paymentId, long amount, RefundExecutionStatus status) {}
