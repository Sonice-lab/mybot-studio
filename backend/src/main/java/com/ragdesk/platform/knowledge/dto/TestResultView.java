package com.ragdesk.platform.knowledge.dto;

import com.ragdesk.platform.knowledge.entity.TestReasonCode;
import com.ragdesk.platform.knowledge.entity.TestResult;

import java.util.List;

// API-05-04 질문별 결과 (API 명세 14장 TestRun.results). BIGINT ID는 문자열
// matchedPages: 기대 페이지 중 찾아온 근거 범위에 든 쪽 (범위 밖 질문·검색 오류는 빈 목록)
public record TestResultView(
    String questionId,
    boolean passed,
    TestReasonCode reasonCode,
    String reason,
    List<Integer> expectedPages,
    List<Integer> matchedPages
) {
    public static TestResultView from(TestResult r) {
        List<Integer> expected = r.getExpectedPagesSnapshot() == null ? List.of() : r.getExpectedPagesSnapshot();
        List<TestResult.Evidence> evidence = r.getEvidence() == null ? List.of() : r.getEvidence();
        List<Integer> matched = expected.stream()
            .filter(p -> evidence.stream().anyMatch(e -> e.pageStart() <= p && p <= e.pageEnd()))
            .toList();
        return new TestResultView(String.valueOf(r.getQuestionId()), r.isPassed(), r.getReasonCode(),
            reason(r.getReasonCode()), r.getExpectedPagesSnapshot(), matched);
    }

    // 운영자 화면에 그대로 보여 줄 한 줄 설명
    private static String reason(TestReasonCode code) {
        return switch (code) {
            case EXPECTED_PAGE_MATCH -> "기대 페이지를 찾았습니다.";
            case EXPECTED_PAGE_MISSING -> "근거는 찾았지만 기대 페이지가 아닙니다.";
            case INSUFFICIENT_EVIDENCE -> "근거가 부족해 답변하지 못했습니다.";
            case OUTSIDE_FALLBACK -> "범위 밖 질문을 거절했습니다.";
            case OUTSIDE_NOT_FALLBACK -> "범위 밖 질문인데 거절하지 않았습니다.";
            case SEARCH_ERROR -> "검색 중 오류가 났습니다.";
            case LLM_ERROR -> "AI 답변 중 오류가 났습니다.";
        };
    }
}
