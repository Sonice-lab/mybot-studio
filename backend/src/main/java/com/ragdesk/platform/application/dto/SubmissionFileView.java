package com.ragdesk.platform.application.dto;

import java.net.URI;
import java.time.Instant;

public record SubmissionFileView(
    URI url,
    Instant expiresAt
) {}
