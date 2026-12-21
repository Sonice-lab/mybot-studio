package com.ragdesk.platform.payment.service;

import java.time.Instant;

final class PaymentOrderActionPolicy {

    private PaymentOrderActionPolicy() {
    }

    static boolean isExpired(Instant expiresAt, Instant now) {
        return now.isAfter(expiresAt);
    }

    static boolean canContinue(
        String status,
        Integer pendingSlot,
        Instant approvalCommittedAt,
        Instant expiresAt,
        Instant now
    ) {
        return "CREATED".equals(status)
            && Integer.valueOf(1).equals(pendingSlot)
            && approvalCommittedAt == null
            && !isExpired(expiresAt, now);
    }

    static boolean canCheckResult(String status) {
        return "PENDING".equals(status)
            || "UNKNOWN".equals(status);
    }
}
