package com.ragdesk.platform.application.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

public record WorkEventView(
    String id,
    String jobId,
    String type,
    String fromStatus,
    String toStatus,
    Instant createdAt,
    @JsonInclude(JsonInclude.Include.NON_NULL) String actorId,
    @JsonInclude(JsonInclude.Include.NON_NULL) String reason,
    @JsonInclude(JsonInclude.Include.NON_NULL) String submissionId,
    @JsonInclude(JsonInclude.Include.NON_NULL) String quoteId,
    @JsonInclude(JsonInclude.Include.NON_NULL) String paymentId
) {}
