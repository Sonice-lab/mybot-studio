package com.ragdesk.platform.payment.refund.entity;

// refund_requests.kind (ERD 4.27 "업무 유형", 값은 상세설계 11장 기준)
// 1차(#31)는 INITIAL(최초 제작비 전액)만 사용. 나머지는 P1 #69
public enum RefundKind {
    INITIAL,
    REPLACEMENT,
    GENERAL_TOKEN,
    LATE_PAYMENT
}
