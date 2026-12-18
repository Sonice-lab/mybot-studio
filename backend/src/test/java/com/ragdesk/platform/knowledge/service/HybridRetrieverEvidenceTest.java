package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

// 근거 임계값(C-10) 판단에 쓰는 최고 코사인 계산만 확인 (Spring·DB 없음, #193)
class HybridRetrieverEvidenceTest {

    private static HybridRetriever.RetrievedChunk chunk(long chunkId) {
        return new HybridRetriever.RetrievedChunk(chunkId, "", "", 1, 1, 0);
    }

    private static SearchHit dense(long chunkId, double score) {
        return new SearchHit(chunkId, score, 1);
    }

    @Test
    void 기준보다_낮으면_근거_부족() {
        double max = HybridRetriever.maxDenseScore(List.of(chunk(1)), List.of(dense(1, 0.24)));

        assertThat(max).isLessThan(HybridRetriever.MIN_DENSE_SCORE);
    }

    // 판단이 >= 이므로 기준값 자체는 통과
    @Test
    void 기준과_같으면_근거_충분() {
        double max = HybridRetriever.maxDenseScore(List.of(chunk(1)), List.of(dense(1, 0.25)));

        assertThat(max).isGreaterThanOrEqualTo(HybridRetriever.MIN_DENSE_SCORE);
    }

    @Test
    void 기준보다_높으면_근거_충분() {
        double max = HybridRetriever.maxDenseScore(List.of(chunk(1)), List.of(dense(1, 0.26)));

        assertThat(max).isGreaterThanOrEqualTo(HybridRetriever.MIN_DENSE_SCORE);
    }

    // 키워드 검색에만 걸린 청크는 코사인이 없음 → 근거로 치지 않음
    @Test
    void 의미_검색에_없는_청크뿐이면_마이너스1() {
        double max = HybridRetriever.maxDenseScore(List.of(chunk(1)), List.of(dense(2, 0.9)));

        assertThat(max).isEqualTo(-1.0);
    }

    @Test
    void 최종_청크_중_가장_높은_코사인을_고른다() {
        double max = HybridRetriever.maxDenseScore(
                List.of(chunk(1), chunk(2), chunk(3)),
                List.of(dense(1, 0.2), dense(2, 0.5), dense(3, 0.3)));

        assertThat(max).isEqualTo(0.5);
    }

    // 최종 3개에 안 든 청크(4번)의 점수는 보지 않음
    @Test
    void 최종_청크에_없는_점수는_무시한다() {
        double max = HybridRetriever.maxDenseScore(
                List.of(chunk(1)),
                List.of(dense(1, 0.2), dense(4, 0.9)));

        assertThat(max).isEqualTo(0.2);
    }
}
