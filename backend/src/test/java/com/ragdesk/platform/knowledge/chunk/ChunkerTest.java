package com.ragdesk.platform.knowledge.chunk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.knowledge.pdf.PageText;
import java.util.List;
import org.junit.jupiter.api.Test;

// 가상 문서 텍스트만 사용 (실제 개인정보·실제 약관 아님)
class ChunkerTest {

    private final Chunker chunker = new Chunker();
    private final ChunkProperties big = new ChunkProperties(800, 100);

    private static PageText page(int no, String text) {
        return new PageText(no, text, false);
    }

    private static PageText failed(int no) {
        return new PageText(no, "", true);
    }

    @Test
    void 세_쪽에_있는_조항은_3쪽에서_시작하고_끝난다() {
        List<ChunkDraft> chunks = chunker.split(List.of(
            page(1, "제1조 (목적) 첫 쪽 조항"),
            page(2, "제2조 (정의) 둘째 쪽 조항"),
            page(3, "제3조 (환불) 셋째 쪽 조항")), big);

        ChunkDraft third = chunks.get(2);
        assertThat(third.headingPath()).isEqualTo("제3조");
        assertThat(third.pageStart()).isEqualTo(3);
        assertThat(third.pageEnd()).isEqualTo(3);
    }

    @Test
    void 두_쪽에_걸친_조항은_쪽_범위로_기록된다() {
        List<ChunkDraft> chunks = chunker.split(List.of(
            page(3, "제5조 (환불 기간) 구매 후"),
            page(4, "7일 이내에 환불할 수 있다.")), big);

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).pageStart()).isEqualTo(3);
        assertThat(chunks.get(0).pageEnd()).isEqualTo(4);
        assertThat(chunks.get(0).content()).contains("구매 후", "7일 이내");
    }

    @Test
    void 장_아래_조항마다_청크가_나오고_제목_경로가_붙는다() {
        List<ChunkDraft> chunks = chunker.split(List.of(
            page(1, "제1장 총칙\n제1조 (목적) 목적 내용\n제2조 (정의) 정의 내용\n제2장 환불\n제5조 (기간) 기간 내용")), big);

        assertThat(chunks).extracting(ChunkDraft::headingPath)
            .containsExactly("제1장 > 제1조", "제1장 > 제2조", "제2장 > 제5조");
        assertThat(chunks.get(0).content()).isEqualTo("제1조 (목적) 목적 내용");
    }

    @Test
    void FAQ는_질문마다_청크가_나오고_답은_질문과_같은_청크에_있다() {
        List<ChunkDraft> chunks = chunker.split(List.of(
            page(1, "Q. 환불되나요?\nA. 7일 이내 가능합니다.\nQ1. 배송은 며칠?\nA. 3일 걸립니다.")), big);

        assertThat(chunks).extracting(ChunkDraft::headingPath)
            .containsExactly("Q. 환불되나요?", "Q1. 배송은 며칠?");
        assertThat(chunks.get(0).content()).contains("A. 7일 이내 가능합니다.");
    }

    @Test
    void 긴_조항은_size_이하로_잘리고_이웃끼리_overlap만큼_겹친다() {
        ChunkProperties small = new ChunkProperties(10, 3);
        List<ChunkDraft> chunks = chunker.split(List.of(
            page(1, "제1조\nABCDEFGHIJKLMNOPQRSTUVWXYZ")), small);

        assertThat(chunks).hasSizeGreaterThan(1);
        assertThat(chunks).allSatisfy(c -> assertThat(c.content().length()).isLessThanOrEqualTo(10));
        for (int i = 0; i + 1 < chunks.size(); i++) {
            String prev = chunks.get(i).content();
            String next = chunks.get(i + 1).content();
            assertThat(next).startsWith(prev.substring(prev.length() - 3));
        }
        assertThat(chunks.get(chunks.size() - 1).content()).endsWith("XYZ");
    }

    @Test
    void 추출_실패_페이지의_글은_어떤_청크에도_없다() {
        List<ChunkDraft> chunks = chunker.split(List.of(
            page(1, "제1조 첫 쪽"),
            new PageText(2, "실패페이지글", true),
            page(3, "제2조 셋째 쪽")), big);

        assertThat(chunks).noneSatisfy(c -> assertThat(c.content()).contains("실패페이지글"));
        assertThat(chunks).extracting(ChunkDraft::pageStart).containsExactly(1, 3);
    }

    @Test
    void 첫_페이지가_실패해도_다음_페이지부터_쪽_번호가_맞다() {
        List<ChunkDraft> chunks = chunker.split(List.of(
            failed(1),
            page(2, "제1조 둘째 쪽")), big);

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).pageStart()).isEqualTo(2);
        assertThat(chunks.get(0).content()).isEqualTo("제1조 둘째 쪽");
    }

    @Test
    void 모든_페이지가_실패하면_빈_목록() {
        assertThat(chunker.split(List.of(failed(1), failed(2)), big)).isEmpty();
    }

    @Test
    void 줄_맨_앞의_제N조에_따라는_제목이_아니라_본문이다() {
        List<ChunkDraft> chunks = chunker.split(List.of(
            page(1, "제1조(목적) 이 약관은 서비스 조건을 정한다.\n제3조에 따라 환불한다.\n제2조 정의")), big);

        assertThat(chunks).extracting(ChunkDraft::headingPath).containsExactly("제1조", "제2조");
        assertThat(chunks.get(0).content()).contains("제3조에 따라 환불한다.");
    }

    @Test
    void 겹침이_크기보다_작지_않으면_설정_오류() {
        assertThatThrownBy(() -> new ChunkProperties(100, 100)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChunkProperties(100, 150)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChunkProperties(0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChunkProperties(100, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 순번은_0부터_차례로_매겨진다() {
        List<ChunkDraft> chunks = chunker.split(List.of(
            page(1, "머리글\n제1조 하나\n제2조 둘\n제3조 셋")), big);

        assertThat(chunks).extracting(ChunkDraft::ordinal).containsExactly(0, 1, 2, 3);
        assertThat(chunks.get(0).headingPath()).isEmpty();
    }
}
