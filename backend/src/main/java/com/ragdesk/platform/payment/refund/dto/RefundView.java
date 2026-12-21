package com.ragdesk.platform.payment.refund.dto;

import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;

import java.time.Instant;
import java.util.List;

// API 명세 14장 RefundView (1차 범위)
// - estimatedAmount: 항목 금액 합계 / finalAmount: 완료 전 null
// - settlementHold: 승인된 최초 환불이 예약 중인 토큰 등으로 실행을 미루는 중 (#69)
// - allowedActions: 보는 사람(고객·운영자)과 상태에 따라 지금 누를 수 있는 버튼 (APPROVE·REJECT·CANCEL)
// BIGINT ID는 문자열 (conventions 6장)
public record RefundView(
    String id,
    String botId,
    RefundKind kind,
    RefundStatus status,
    String reason,
    Instant requestedAt,
    long estimatedAmount,
    Long finalAmount,
    Instant pgStartedAt,
    boolean settlementHold,
    List<RefundItemView> items,
    List<String> allowedActions
) {}
