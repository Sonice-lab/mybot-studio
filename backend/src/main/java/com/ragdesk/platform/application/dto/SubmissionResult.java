package com.ragdesk.platform.application.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

public record SubmissionResult(
    @JsonUnwrapped SubmissionView submission,
    String roomId
) {}
