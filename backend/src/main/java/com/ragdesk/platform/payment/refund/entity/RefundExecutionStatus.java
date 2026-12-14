package com.ragdesk.platform.payment.refund.entity;

// refund_items.status, refund_attempts.status (ERD 5장 "환불 항목/시도"는 같은 값)
public enum RefundExecutionStatus {
    READY,
    PROCESSING,
    UNKNOWN,     // P1 #69
    FAILED,
    SUCCEEDED
}
