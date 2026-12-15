package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.knowledge.entity.TestQuestionKind;
import com.ragdesk.platform.knowledge.entity.TestReasonCode;
import com.ragdesk.platform.knowledge.entity.TestResult;
import com.ragdesk.platform.knowledge.service.AutoTestJudge.Judgement;
import com.ragdesk.platform.knowledge.service.AutoTestJudge.Summary;
import com.ragdesk.platform.knowledge.service.HybridRetriever.RetrievedChunk;
import com.ragdesk.platform.knowledge.service.HybridRetriever.SearchResult;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

// 자동 테스트 판정·집계 계산만 확인 (Spring·DB 없음, #45). 예시는 상세설계 7장·이슈 테스트 항목
class AutoTestJudgeTest {

    private static final TestQuestionKind CUSTOMER = TestQuestionKind.CUSTOMER;
    private static final TestQuestionKind OUTSIDE = TestQuestionKind.OUTSIDE;

    // 쪽 범위 [시작, 끝] 목록으로 검색 결과를 만듦
    private static SearchResult found(boolean sufficient, int[]... pages) {
        List<RetrievedChunk> chunks = Arrays.stream(pages)
                .map(p -> new RetrievedChunk(1L, "", "", p[0], p[1], 0))
                .toList();
        return new SearchResult(chunks, sufficient);
    }

    private static int[] page(int p) {
        return new int[] {p, p};
    }

    // ===== 2-1 질문 1개 판정 =====

    @Test
    void 최종_청크_중_하나가_기대_페이지면_통과() {
        Judgement j = AutoTestJudge.judge(CUSTOMER, List.of(3), found(true, page(6), page(3), page(7)));

        assertThat(j).isEqualTo(new Judgement(TestReasonCode.EXPECTED_PAGE_MATCH, true));
    }

    @Test
    void 기대_페이지가_없으면_실패() {
        Judgement j = AutoTestJudge.judge(CUSTOMER, List.of(3), found(true, page(6), page(7), page(8)));

        assertThat(j).isEqualTo(new Judgement(TestReasonCode.EXPECTED_PAGE_MISSING, false));
    }

    // 청크가 2~4쪽에 걸쳐 있으면 3쪽도 포함
    @Test
    void 여러_쪽에_걸친_청크도_겹치면_통과() {
        Judgement j = AutoTestJudge.judge(CUSTOMER, List.of(3), found(true, new int[] {2, 4}));

        assertThat(j.passed()).isTrue();
    }

    @Test
    void 기대_페이지_여러_개_중_하나만_겹쳐도_통과() {
        Judgement j = AutoTestJudge.judge(CUSTOMER, List.of(3, 9), found(true, page(9)));

        assertThat(j.passed()).isTrue();
    }

    @Test
    void 근거가_부족하면_페이지가_겹쳐도_실패() {
        Judgement j = AutoTestJudge.judge(CUSTOMER, List.of(3), found(false, page(3)));

        assertThat(j).isEqualTo(new Judgement(TestReasonCode.INSUFFICIENT_EVIDENCE, false));
    }

    @Test
    void 기대_페이지가_비어_있으면_겹침_없음으로_본다() {
        Judgement j = AutoTestJudge.judge(CUSTOMER, null, found(true, page(3)));

        assertThat(j.code()).isEqualTo(TestReasonCode.EXPECTED_PAGE_MISSING);
    }

    @Test
    void 범위_밖_질문은_거절하면_통과() {
        Judgement j = AutoTestJudge.judge(OUTSIDE, null, found(false));

        assertThat(j).isEqualTo(new Judgement(TestReasonCode.OUTSIDE_FALLBACK, true));
    }

    @Test
    void 범위_밖_질문에_근거를_찾으면_실패() {
        Judgement j = AutoTestJudge.judge(OUTSIDE, null, found(true, page(1)));

        assertThat(j).isEqualTo(new Judgement(TestReasonCode.OUTSIDE_NOT_FALLBACK, false));
    }

    // ===== 2-2 3기준 집계 =====

    // 고객 질문 customerPass/customerTotal개, 범위 밖 질문 2개 중 outsidePass개 통과
    private static List<TestResult> results(int customerTotal, int customerPass, int outsidePass) {
        List<TestResult> list = new ArrayList<>();
        for (int i = 0; i < customerTotal; i++) list.add(result(CUSTOMER, i < customerPass));
        for (int i = 0; i < 2; i++) list.add(result(OUTSIDE, i < outsidePass));
        return list;
    }

    private static TestResult result(TestQuestionKind kind, boolean passed) {
        return TestResult.builder().kind(kind).passed(passed).now(Instant.EPOCH).build();
    }

    @Test
    void 고객_5개_중_4개면_통과() {
        Summary s = AutoTestJudge.summarize(results(5, 4, 2), 0, 10);

        assertThat(s).isEqualTo(new Summary(5, 4, 2, true));
    }

    @Test
    void 고객_5개_중_3개면_불합격() {
        assertThat(AutoTestJudge.summarize(results(5, 3, 2), 0, 10).passed()).isFalse();
    }

    @Test
    void 범위_밖_2개_중_1개만_거절하면_불합격() {
        assertThat(AutoTestJudge.summarize(results(5, 5, 1), 0, 10).passed()).isFalse();
    }

    @Test
    void 추출_실패_10퍼센트까지는_통과() {
        assertThat(AutoTestJudge.summarize(results(5, 5, 2), 10, 100).passed()).isTrue();
    }

    @Test
    void 추출_실패가_10퍼센트를_넘으면_불합격() {
        assertThat(AutoTestJudge.summarize(results(5, 5, 2), 11, 100).passed()).isFalse();
    }
}
