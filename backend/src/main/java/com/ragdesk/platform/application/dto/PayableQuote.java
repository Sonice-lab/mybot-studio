package com.ragdesk.platform.application.dto;

public record PayableQuote(
    Long quoteId,
    Long jobId,
    long amount,
    String currency
) {
}
