package com.ragdesk.platform.knowledge.eval;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.knowledge.eval.EvalChunking.Mode;
import com.ragdesk.platform.knowledge.eval.EvalScoring.Pages;
import com.ragdesk.platform.knowledge.eval.EvalScoring.Search;
import com.ragdesk.platform.knowledge.eval.EvalScoring.Table;
import java.util.List;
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
}
