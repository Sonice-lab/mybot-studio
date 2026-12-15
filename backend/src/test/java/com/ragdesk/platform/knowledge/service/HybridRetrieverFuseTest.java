package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.api.Test;

// RRF 순위 섞기 계산만 확인 (Spring·DB 없음)
class HybridRetrieverFuseTest {

    private static SearchHit hit(long chunkId, int rank) {
        return new SearchHit(chunkId, 0, rank);
    }

    // 1/(60+1) + 1/(60+2) 처럼 두 검색 점수를 더함
    @Test
    void 두_검색_순위를_더해_점수를_만든다() {
        List<HybridRetriever.Fused> fused = HybridRetriever.fuse(
                List.of(hit(1, 1)), List.of(hit(1, 2)), 60, 3);

        assertThat(fused).hasSize(1);
        assertThat(fused.get(0).score()).isCloseTo(1.0 / 61 + 1.0 / 62, within(1e-12));
    }

    // 양쪽에 다 나온 청크(3)가 한쪽 1등(1·2)보다 위
    @Test
    void 양쪽에_다_나온_청크가_위로_온다() {
        List<HybridRetriever.Fused> fused = HybridRetriever.fuse(
                List.of(hit(1, 1), hit(3, 2)),
                List.of(hit(2, 1), hit(3, 2)),
                60, 3);

        assertThat(fused).extracting(HybridRetriever.Fused::chunkId).containsExactly(3L, 1L, 2L);
    }

    // 점수가 같으면 id가 작은 쪽이 먼저 → 같은 입력이면 항상 같은 결과
    @Test
    void 같은_점수면_id_순서다() {
        List<HybridRetriever.Fused> fused = HybridRetriever.fuse(
                List.of(hit(9, 1)), List.of(hit(4, 1)), 60, 3);

        assertThat(fused).extracting(HybridRetriever.Fused::chunkId).containsExactly(4L, 9L);
    }

    @Test
    void 최종_개수만큼만_준다() {
        List<HybridRetriever.Fused> fused = HybridRetriever.fuse(
                List.of(hit(1, 1), hit(2, 2), hit(3, 3), hit(4, 4)),
                List.of(hit(5, 1)),
                60, 3);

        assertThat(fused).hasSize(3);
    }

    @Test
    void 둘_다_비면_빈_목록() {
        assertThat(HybridRetriever.fuse(List.of(), List.of(), 60, 3)).isEmpty();
    }
}
