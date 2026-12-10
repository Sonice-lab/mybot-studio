package com.ragdesk.platform.knowledge.dto;

import com.ragdesk.platform.knowledge.entity.GenerationRun;
import com.ragdesk.platform.knowledge.entity.GenerationRunStatus;

import java.time.Instant;

// API-05-01 목록 항목 (API 명세 14장 GenerationRun). BIGINT ID는 문자열 (conventions 6장)
// finishedAt = DB의 ended_at (명세 이름을 따름)
public record GenerationRunView(
    String id,
    String versionId,
    GenerationRunStatus status,
    Instant startedAt,
    Instant finishedAt,
    String errorCode
) {
    public static GenerationRunView from(GenerationRun run) {
        return new GenerationRunView(
            String.valueOf(run.getId()),
            String.valueOf(run.getKnowledgeVersionId()),
            run.getStatus(),
            run.getStartedAt(),
            run.getEndedAt(),
            run.getErrorCode());
    }
}
