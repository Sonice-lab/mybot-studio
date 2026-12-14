package com.ragdesk.platform.application.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import java.time.Instant;

public record JobView(
    String id,
    String kind,
    String botId,
    String roomId,
    ProductionJobStatus status,
    String displayStatus,
    @JsonInclude(JsonInclude.Include.ALWAYS) String assignedAdminId,
    Instant createdAt,
    Instant updatedAt
) {
    public static JobView fromInitialApplication(ProductionJob job) {
        return new JobView(
            job.getId().toString(),
            job.getKind(),
            job.getBotId().toString(),
            job.getRoomId().toString(),
            job.getStatus(),
            "상담 중",
            null,
            job.getCreatedAt(),
            job.getUpdatedAt()
        );
    }
}
