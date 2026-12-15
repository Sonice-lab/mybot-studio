package com.ragdesk.platform.knowledge.eval;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.knowledge.eval.EvalDataset.EvalQuestion;
import com.ragdesk.platform.knowledge.eval.EvalDataset.Kind;
import com.ragdesk.platform.knowledge.pdf.PageText;
import java.util.List;
import org.junit.jupiter.api.Test;

// #47 1단계: 평가 자료를 제대로 읽는지만 확인 (AI·DB 없음)
class EvalDatasetTest {

    @Test
    void 연속_질문을_뺀_고객_질문_60개와_범위_밖_질문_6개를_읽는다() {
        List<EvalQuestion> questions = EvalDataset.questions();

        assertThat(questions).filteredOn(q -> q.kind() == Kind.CUSTOMER).hasSize(60);
        assertThat(questions).filteredOn(q -> q.kind() == Kind.OUTSIDE).hasSize(6);
        assertThat(questions).extracting(EvalQuestion::id)
            .doesNotContain("A-C02", "B-C02", "D-C02")
            .doesNotHaveDuplicates();
        // 고객 질문은 모두 정답 쪽이 있고, 범위 밖 질문은 없음
        assertThat(questions).allSatisfy(q ->
            assertThat(q.expectedPages().isEmpty()).isEqualTo(q.kind() == Kind.OUTSIDE));
    }

    @Test
    void 정답_쪽은_세미콜론으로_여러_쪽을_읽는다() {
        EvalQuestion twoPages = EvalDataset.parseLine(
            "A-C21,A,CUSTOMER,상품을 받은 뒤에도 주문 취소가 되나요?,3;4,\"헷갈리는 주제(취소·반품), 3쪽\"");

        assertThat(twoPages.expectedPages()).containsExactly(3, 4);
        assertThat(twoPages.note()).isEqualTo("헷갈리는 주제(취소·반품), 3쪽"); // 따옴표 안 쉼표 유지
        assertThat(EvalDataset.parsePages("")).isEmpty();
        // 질문 칸에 쉼표가 있어도 6칸 (실제 D-C17 모양)
        assertThat(EvalDataset.parseLine("D-C17,D,CUSTOMER,\"서류가 필요하고, 언제까지?\",7;8,[청킹]").question())
            .isEqualTo("서류가 필요하고, 언제까지?");
    }

    @Test
    void 문서를_쪽_표시대로_나눈다() {
        assertPages("A", 9);
        assertPages("B", 10);
        assertPages("D", 10);
    }

    // 1쪽부터 빠짐없이 이어지고, 빈 쪽과 남은 쪽 표시가 없어야 함
    private void assertPages(String shop, int expectedCount) {
        List<PageText> pages = EvalDataset.pages(shop);

        assertThat(pages).hasSize(expectedCount);
        for (int i = 0; i < pages.size(); i++) {
            assertThat(pages.get(i).pageNo()).isEqualTo(i + 1);
            assertThat(pages.get(i).text()).isNotBlank().doesNotContain("<!-- page");
        }
    }
}
