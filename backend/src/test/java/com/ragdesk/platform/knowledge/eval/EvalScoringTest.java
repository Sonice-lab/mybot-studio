package com.ragdesk.platform.knowledge.eval;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.knowledge.eval.EvalChunking.Mode;
import com.ragdesk.platform.knowledge.eval.EvalDataset.Kind;
import com.ragdesk.platform.knowledge.eval.EvalScoring.CosineTable;
import com.ragdesk.platform.knowledge.eval.EvalScoring.OutsideResult;
import com.ragdesk.platform.knowledge.eval.EvalScoring.OutsideTable;
import com.ragdesk.platform.knowledge.eval.EvalScoring.Pages;
import com.ragdesk.platform.knowledge.eval.EvalScoring.Score;
import com.ragdesk.platform.knowledge.eval.EvalScoring.Search;
import com.ragdesk.platform.knowledge.eval.EvalScoring.Table;
import com.ragdesk.platform.knowledge.service.CitationValidator;
import com.ragdesk.platform.knowledge.service.RagAnswerService;
import com.ragdesk.platform.knowledge.service.RagAnswerService.Outcome;
import com.ragdesk.platform.knowledge.service.SearchHit;
import java.util.List;
import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;

// #47 판정 규칙과 결과표 모양 (DB·AI 없음)
class EvalScoringTest {

    @Test
    void 정답_쪽이_상위_3개에_있으면_PASS_없으면_FAIL() {
        List<Pages> top = List.of(new Pages(2, 2), new Pages(4, 4), new Pages(9, 9));

        assertThat(EvalScoring.pass(top, List.of(4))).isTrue();
        assertThat(EvalScoring.pass(top, List.of(6))).isFalse();
        assertThat(EvalScoring.pass(List.of(), List.of(4))).isFalse(); // 검색 결과가 없으면 FAIL
    }

    @Test
    void 정답_쪽이_여러_개면_하나만_맞아도_PASS() {
        assertThat(EvalScoring.pass(List.of(new Pages(3, 3)), List.of(3, 4))).isTrue();
        assertThat(EvalScoring.pass(List.of(new Pages(5, 5)), List.of(3, 4))).isFalse();
    }

    @Test
    void 두_군데_질문은_정답_쪽이_모두_나와야_PASS() {
        var both = EvalDataset.parseLine("X-H01,A,CUSTOMER,질문,3;6,[두군데]");
        var single = EvalDataset.parseLine("X-H02,A,CUSTOMER,질문,3,[오타]");

        assertThat(EvalScoring.passHard(List.of(new Pages(3, 3), new Pages(9, 9)), both)).isFalse();
        assertThat(EvalScoring.passHard(List.of(new Pages(6, 6), new Pages(3, 3)), both)).isTrue();
        assertThat(EvalScoring.passHard(List.of(new Pages(3, 3)), single)).isTrue();
    }

    @Test
    void 백분위는_작은_순서로_세워_고른다() {
        List<Long> values = List.of(50L, 10L, 40L, 20L, 30L);

        assertThat(EvalScoring.percentile(values, 50)).isEqualTo(30);
        assertThat(EvalScoring.percentile(values, 95)).isEqualTo(50);
    }

    // 여러 쪽에 걸친 청크(6~7쪽)는 그 사이 모든 쪽을 가진 것으로 봄
    @Test
    void 여러_쪽에_걸친_청크는_범위_안의_쪽이면_PASS() {
        List<Pages> top = List.of(new Pages(5, 7));

        assertThat(EvalScoring.pass(top, List.of(6))).isTrue();
        assertThat(EvalScoring.pass(top, List.of(7))).isTrue();
        assertThat(EvalScoring.pass(top, List.of(8))).isFalse();
    }

    @Test
    void 합산은_세_문서_질문을_모두_합쳐_계산하고_표로_찍는다() {
        Table table = new Table();
        table.record(Mode.ARTICLE, Search.HYBRID, "A", true);
        table.record(Mode.ARTICLE, Search.HYBRID, "A", false);
        table.record(Mode.ARTICLE, Search.HYBRID, "B", true);
        table.record(Mode.ARTICLE, Search.HYBRID, "D", true);

        assertThat(table.score(Mode.ARTICLE, Search.HYBRID, "A").recall()).isEqualTo(0.5);
        assertThat(table.total(Mode.ARTICLE, Search.HYBRID).recall()).isEqualTo(0.75); // 3/4 (문서 평균 0.83 아님)

        String markdown = table.toMarkdown();
        assertThat(markdown.lines()).hasSize(2 + 9); // 머리 2줄 + 방식 3 × 검색 3
        assertThat(markdown).contains("| ARTICLE | HYBRID | 0.50 (1/2) | 1.00 (1/1) | 1.00 (1/1) | 0.75 (3/4) |");
    }

    // 근거 판단과 같은 기준: 최종 3개 중 dense 후보에 든 청크의 코사인 최댓값
    @Test
    void 최고_코사인은_최종_3개_중_dense_후보에_든_청크만_본다() {
        List<SearchHit> dense = List.of(new SearchHit(1L, 0.82, 1), new SearchHit(2L, 0.61, 2), new SearchHit(3L, 0.40, 3));

        assertThat(EvalScoring.topCosine(List.of(2L, 3L, 9L), dense)).hasValue(0.61); // 9번은 키워드로만 올라옴 → 제외
        assertThat(EvalScoring.topCosine(List.of(9L), dense)).isEmpty();              // 모두 dense 밖 → 값 없음
    }

    @Test
    void 고객과_범위_밖의_최고_코사인을_최소_평균_최대로_나란히_찍는다() {
        CosineTable table = new CosineTable();
        table.record(Mode.ARTICLE, Kind.CUSTOMER, OptionalDouble.of(0.70));
        table.record(Mode.ARTICLE, Kind.CUSTOMER, OptionalDouble.of(0.90));
        table.record(Mode.ARTICLE, Kind.CUSTOMER, OptionalDouble.empty());
        table.record(Mode.ARTICLE, Kind.OUTSIDE, OptionalDouble.of(0.30));
        table.record(Mode.ARTICLE, Kind.OUTSIDE, OptionalDouble.of(0.50));
        table.record(Mode.PARAGRAPH, Kind.CUSTOMER, OptionalDouble.of(0.60));
        table.record(Mode.PARAGRAPH, Kind.OUTSIDE, OptionalDouble.of(0.65));

        String markdown = table.toMarkdown();
        assertThat(markdown.lines()).hasSize(2 + 3); // 머리 2줄 + 청크 방식 3
        assertThat(markdown).contains("| ARTICLE | 0.7000 | 0.8000 | 0.9000 | 0.3000 | 0.4000 | 0.5000 | 안 겹침 | 1/0 |");
        assertThat(markdown).contains("| PARAGRAPH | 0.6000 | 0.6000 | 0.6000 | 0.6500 | 0.6500 | 0.6500 | 겹침 | 0/0 |");
        assertThat(markdown).contains("| ARTICLE_HEADING | - | - | - | - | - | - | - | 0/0 |");
    }

    // 범위 밖 질문: "제대로 거절"만 성공. 답 모양 오류·호출 오류는 따로 셈
    @Test
    void 범위_밖_질문은_근거_부족이나_모른다는_답만_거절_성공() {
        assertThat(EvalScoring.classify(Outcome.FALLBACK, RagAnswerService.INSUFFICIENT_EVIDENCE)).isEqualTo(OutsideResult.REFUSED);
        assertThat(EvalScoring.classify(Outcome.FALLBACK, CitationValidator.EMPTY_ANSWER)).isEqualTo(OutsideResult.REFUSED);
        assertThat(EvalScoring.classify(Outcome.ANSWERED, null)).isEqualTo(OutsideResult.ANSWERED);
        assertThat(EvalScoring.classify(Outcome.FALLBACK, CitationValidator.INVALID_OUTPUT)).isEqualTo(OutsideResult.MALFORMED);
        assertThat(EvalScoring.classify(Outcome.FALLBACK, CitationValidator.NO_CITATION)).isEqualTo(OutsideResult.MALFORMED);
        assertThat(EvalScoring.classify(Outcome.FALLBACK, CitationValidator.INVALID_CITATION)).isEqualTo(OutsideResult.MALFORMED);
        assertThat(EvalScoring.classify(Outcome.ERROR, RagAnswerService.LLM_ERROR)).isEqualTo(OutsideResult.ERROR);
    }

    @Test
    void 범위_밖_거절률을_문서별_합산으로_세고_목표_충족을_표에_적는다() {
        OutsideTable table = new OutsideTable();
        // ARTICLE: 6개 중 5개 거절 → 0.83 미달 (답함 1)
        for (String shop : EvalScoring.SHOPS) {
            table.record(Mode.ARTICLE, shop, OutsideResult.REFUSED);
            table.record(Mode.ARTICLE, shop, shop.equals("B") ? OutsideResult.ANSWERED : OutsideResult.REFUSED);
        }
        // PARAGRAPH: 6개 모두 거절이지만 1개는 형식 오류 → 거절률 5/6, 형식 오류 칸 1
        table.record(Mode.PARAGRAPH, "A", OutsideResult.MALFORMED);
        table.record(Mode.PARAGRAPH, "A", OutsideResult.REFUSED);
        for (String shop : List.of("B", "D")) {
            table.record(Mode.PARAGRAPH, shop, OutsideResult.REFUSED);
            table.record(Mode.PARAGRAPH, shop, OutsideResult.REFUSED);
        }

        assertThat(table.refusal(Mode.ARTICLE, "B").recall()).isEqualTo(0.5);
        assertThat(table.totalRefusal(Mode.ARTICLE)).isEqualTo(new Score(5, 6));

        String markdown = table.toMarkdown();
        assertThat(markdown.lines()).hasSize(2 + 3); // 머리 2줄 + 청크 방식 3
        assertThat(markdown).contains("| ARTICLE | 1.00 (2/2) | 0.50 (1/2) | 1.00 (2/2) | 0.83 (5/6) | 1 | 0 | 0 | 미달 |");
        assertThat(markdown).contains("| PARAGRAPH | 0.50 (1/2) | 1.00 (2/2) | 1.00 (2/2) | 0.83 (5/6) | 0 | 1 | 0 | 미달 |");
    }
}
