package com.ragdesk.platform.application.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.ragdesk.platform.payment.service.ProductionPaymentQueryService.OrderSummary;
import com.ragdesk.platform.payment.service.ProductionPaymentQueryService.PaymentSummary;
import java.time.Instant;
import java.util.List;

public sealed interface JobDetail permits JobDetail.Customer, JobDetail.Admin {

    record Customer(
        @JsonUnwrapped JobView job,
        @JsonInclude(JsonInclude.Include.ALWAYS) SubmissionView latestSubmission,
        @JsonInclude(JsonInclude.Include.ALWAYS) QuoteView latestQuote,
        @JsonInclude(JsonInclude.Include.ALWAYS) OrderSummary pendingOrder,
        List<String> allowedActions
    ) implements JobDetail {
    }

    record Admin(
        @JsonUnwrapped JobView job,
        @JsonInclude(JsonInclude.Include.ALWAYS) SubmissionView latestSubmission,
        @JsonInclude(JsonInclude.Include.ALWAYS) QuoteView latestQuote,
        @JsonInclude(JsonInclude.Include.ALWAYS) OrderSummary pendingOrder,
        @JsonInclude(JsonInclude.Include.ALWAYS) PaymentSummary paymentSummary,
        List<String> allowedActions
    ) implements JobDetail {
    }

    record QuoteView(
        String id,
        String jobId,
        String submissionId,
        long amount,
        String currency,
        String reason,
        String status,
        Instant expiresAt,
        @JsonInclude(JsonInclude.Include.ALWAYS) Instant agreedAt
    ) {
    }
}
