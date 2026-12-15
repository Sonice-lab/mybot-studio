package com.ragdesk.platform.knowledge.eval;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.knowledge.chunk.ChunkDraft;
import com.ragdesk.platform.knowledge.chunk.ChunkProperties;
import com.ragdesk.platform.knowledge.chunk.Chunker;
import com.ragdesk.platform.knowledge.eval.EvalChunking.Mode;
import com.ragdesk.platform.knowledge.pdf.PageText;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

// #47 2단계: 평가 문서를 방식 3가지로 잘라 보기 (DB·AI 없음)
class EvalChunkingTest {

    // 쪽 본문에서 조항·질문 제목 줄 (Chunker가 제목으로 알아봐야 하는 줄)
    private static final Pattern HEADING_LINE = Pattern.compile("(?m)^(제\\d+조|Q\\d+\\.)");

    private final Chunker chunker = new Chunker();
    private final ChunkProperties config = EvalChunking.defaultProperties();

    @ParameterizedTest
    @ValueSource(strings = {"A", "B", "D"})
    void 문서를_세_방식으로_자르고_쪽_번호를_남긴다(String shop) {
        List<PageText> pages = EvalDataset.pages(shop);
        int lastPage = pages.getLast().pageNo();

        // md의 "## " 제목 표시가 지워져 PDF 글과 같은 모양
        assertThat(pages).allSatisfy(p -> assertThat(p.text()).doesNotContainPattern("(?m)^#"));

        // 운영 Chunker가 제목 줄마다 제목 경로를 붙였는지 (제목을 못 찾으면 이 수가 모자람)
        List<ChunkDraft> raw = chunker.split(pages, config);
        long headingLines = pages.stream().mapToLong(p -> HEADING_LINE.matcher(p.text()).results().count()).sum();
        assertThat(raw.stream().map(ChunkDraft::headingPath).filter(h -> !h.isBlank()).distinct())
            .hasSize((int) headingLines);

        StringBuilder report = new StringBuilder(shop + " 제목 " + headingLines + "개");
        for (Mode mode : Mode.values()) {
            List<ChunkDraft> chunks = EvalChunking.chunks(mode, pages, chunker, config);

            assertThat(chunks).isNotEmpty().allSatisfy(c -> {
                assertThat(c.headingPath()).isEmpty();   // 세 방식 모두 content만 검색에 씀
                assertThat(c.content()).isNotBlank();
                assertThat(c.pageStart()).isBetween(1, lastPage); // 판정에 쓰는 쪽 번호
                assertThat(c.pageEnd()).isBetween(c.pageStart(), lastPage);
            });
            double average = chunks.stream().mapToInt(c -> c.content().length()).average().orElse(0);
            if (mode == Mode.PARAGRAPH) {
                assertThat(chunks).allSatisfy(c -> assertThat(c.content().length()).isLessThanOrEqualTo(config.size()));
                // 공정한 비교: 문단 청크 평균이 조항 청크 평균의 ±50% 안
                int articleAverage = EvalChunking.articleAverageLength(pages, chunker, config);
                assertThat(average).isBetween(articleAverage * 0.5, articleAverage * 1.5);
            }
            report.append(" / ").append(mode).append(' ').append(chunks.size())
                .append("개(평균 ").append(Math.round(average))
                .append("자, 최대 ").append(chunks.stream().mapToInt(c -> c.content().length()).max().orElse(0)).append("자)");
        }
        System.out.println("[eval-chunk] " + report); // 보고용 숫자
    }

    @Test
    void 너무_긴_문단은_운영_Chunker처럼_겹쳐_자른다() {
        ChunkProperties small = new ChunkProperties(10, 3);

        // 0~9, 7~16, 14~19 (앞 조각 끝 3글자와 겹침)
        assertThat(EvalChunking.cut("abcdefghijklmnopqrst", small))
            .containsExactly("abcdefghij", "hijklmnopq", "opqrst");
    }
}
