package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.entity.QuoteStatus;
import java.time.Instant;

final class QuoteActionPolicy {

    private QuoteActionPolicy() {
    }

    static boolean canRegister(ProductionJobStatus jobStatus) {
        return jobStatus == ProductionJobStatus.REVIEWING;
    }

    static boolean isUnexpired(
        QuoteStatus quoteStatus,
        Instant expiresAt,
        Instant now
    ) {
        return quoteStatus != QuoteStatus.EXPIRED
            && expiresAt != null
            && now.isBefore(expiresAt);
    }

    static boolean canAgree(
        ProductionJobStatus jobStatus,
        QuoteStatus quoteStatus,
        Instant expiresAt,
        Instant now
    ) {
        return jobStatus == ProductionJobStatus.QUOTED
            && quoteStatus == QuoteStatus.OFFERED
            && isUnexpired(quoteStatus, expiresAt, now);
    }

    static boolean canCreatePaymentOrder(
        ProductionJobStatus jobStatus,
        QuoteStatus quoteStatus,
        Instant expiresAt,
        Instant now
    ) {
        return jobStatus == ProductionJobStatus.QUOTED
            && quoteStatus == QuoteStatus.AGREED
            && isUnexpired(quoteStatus, expiresAt, now);
    }
}
