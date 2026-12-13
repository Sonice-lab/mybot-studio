package com.ragdesk.platform.application.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

public record AdminJobListItem(
    @JsonUnwrapped JobView job,
    @JsonInclude(JsonInclude.Include.ALWAYS) String customerName,
    @JsonInclude(JsonInclude.Include.ALWAYS) String siteName
) {
}
