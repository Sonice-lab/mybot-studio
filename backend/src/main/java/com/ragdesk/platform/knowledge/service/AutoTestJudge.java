package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.knowledge.entity.TestQuestionKind;
import com.ragdesk.platform.knowledge.entity.TestReasonCode;
import com.ragdesk.platform.knowledge.entity.TestResult;
import com.ragdesk.platform.knowledge.service.HybridRetriever.SearchResult;

import java.util.List;

// 자동 테스트 판정·집계 (#45, 상세설계 7장 BR-GEN-02). DB·외부 호출 없는 계산만
// 검색 예외(SEARCH_ERROR)는 판정이 아니라 호출하는 쪽에서 처리
public final class AutoTestJudge {

    private AutoTestJudge() {}

    public record Judgement(TestReasonCode code, boolean passed) {}

    public record Summary(int customerTotal, int customerPass, int outsidePass, boolean passed) {}

    // 질문 1개 판정. 고객 질문은 근거가 충분하고 최종 청크 중 하나가 기대 페이지와 겹치면 통과
    public static Judgement judge(TestQuestionKind kind, List<Integer> expectedPages, SearchResult result) {
        if (kind == TestQuestionKind.OUTSIDE) {
            return result.evidenceSufficient()
                    ? new Judgement(TestReasonCode.OUTSIDE_NOT_FALLBACK, false)
                    : new Judgement(TestReasonCode.OUTSIDE_FALLBACK, true);
        }
        if (!result.evidenceSufficient()) {
            return new Judgement(TestReasonCode.INSUFFICIENT_EVIDENCE, false);
        }
        // 기대 페이지 누락은 테스트 시작 때 막지만(테스트 준비 불가), 들어오면 겹침 없음으로 봄
        boolean match = expectedPages != null && result.chunks().stream().anyMatch(c ->
                expectedPages.stream().anyMatch(p -> c.pageStart() <= p && p <= c.pageEnd()));
        return match
                ? new Judgement(TestReasonCode.EXPECTED_PAGE_MATCH, true)
                : new Judgement(TestReasonCode.EXPECTED_PAGE_MISSING, false);
    }

    // 3기준 모두 충족해야 합격: 고객 통과율 80% 이상, 범위 밖 2/2 거절, 추출 실패 10% 이하
    // 소수 오차를 피하려고 비율을 정수 곱셈으로 비교
    public static Summary summarize(List<TestResult> results, int failedPages, int totalPages) {
        int customerTotal = 0;
        int customerPass = 0;
        int outsidePass = 0;
        for (TestResult r : results) {
            if (r.getKind() == TestQuestionKind.CUSTOMER) {
                customerTotal++;
                if (r.isPassed()) customerPass++;
            } else if (r.isPassed()) {
                outsidePass++;
            }
        }
        boolean passed = customerPass * 10 >= customerTotal * 8
                && outsidePass == 2
                && failedPages * 10 <= totalPages;
        return new Summary(customerTotal, customerPass, outsidePass, passed);
    }
}
