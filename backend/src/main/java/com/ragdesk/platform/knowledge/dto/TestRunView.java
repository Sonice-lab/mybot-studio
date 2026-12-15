package com.ragdesk.platform.knowledge.dto;

import com.ragdesk.platform.knowledge.entity.TestRun;
import com.ragdesk.platform.knowledge.entity.TestRunStatus;

import java.time.Instant;
import java.util.List;

// API-05-03 목록 항목·API-05-04 상세 (API 명세 14장 TestRun). BIGINT ID는 문자열
// 비율은 0~1. 끝까지 채점하지 못한 실행(대기·실행 중·실패)은 searchPassRate·outOfScopePassed가 null
// results는 상세에서만 채움 (목록은 null)
public record TestRunView(
    String id,
    String versionId,
    String settingId,
    TestRunStatus status,
    Double searchPassRate,
    Boolean outOfScopePassed,
    Double extractionFailureRate,
    Boolean passed,
    Instant createdAt,
    List<TestResultView> results
) {
    public static TestRunView from(TestRun run, List<TestResultView> results) {
        boolean graded = run.getStatus() == TestRunStatus.SUCCEEDED;
        return new TestRunView(
            String.valueOf(run.getId()),
            String.valueOf(run.getKnowledgeVersionId()),
            String.valueOf(run.getSettingId()),
            run.getStatus(),
            graded && run.getCustomerTotal() > 0 ? (double) run.getCustomerPass() / run.getCustomerTotal() : null,
            graded ? run.getOutsidePass() == 2 : null,
            run.getTotalPages() > 0 ? (double) run.getFailedPages() / run.getTotalPages() : null,
            run.getPassed(),
            run.getCreatedAt(),
            results);
    }
}
