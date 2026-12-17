package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.knowledge.entity.Chunk;
import com.ragdesk.platform.knowledge.repository.ChunkRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

// 키워드 검색 + 의미 검색을 순위로 섞어 근거 청크를 고름 (#44, 상세설계 8장)
// 쓰는 곳: #45 자동 테스트, #46 검수, #49 방문자 질문 (RagAnswerService를 거쳐)
@Slf4j
@Service
@RequiredArgsConstructor
public class HybridRetriever {

    // shortcut: 문서 초기값(상세설계 8장). bot_settings.retrieval_config 형식이 #47 평가 뒤 확정되면 settingId로 읽기
    static final int CANDIDATES = 10;   // 각 검색에서 가져올 후보 수
    static final int RRF_K = 60;        // 순위 차이를 얼마나 완만하게 볼지 (클수록 완만)
    static final int TOP_K = 3;         // 최종 근거 수
    // 근거 임계값(C-10): 오타·일상어 질문(최저 0.26)이 막히지 않게 0.35에서 내림 (#230, docs/search-eval-results.md 6장)
    // shortcut: 평가 질문에 맞춘 값이고 범위 밖 질문 일부는 LLM이 거절해야 함. 실제 거절 로그를 보고 조정. bot_settings.retrieval_config가 정해지면 settingId로 읽기
    static final double MIN_DENSE_SCORE = 0.25;

    private final DenseRetriever denseRetriever;
    private final SparseRetriever sparseRetriever;
    private final ChunkRepository chunkRepository;

    // 근거 청크 1개: 프롬프트(7단계)에 넣을 본문·제목 경로·쪽 번호까지 같이 줌
    public record RetrievedChunk(Long chunkId, String headingPath, String content,
                                 int pageStart, int pageEnd, double score) {}

    // evidenceSufficient=false면 LLM을 부르지 않고 FALLBACK (이슈 #44 답변 흐름)
    public record SearchResult(List<RetrievedChunk> chunks, boolean evidenceSufficient) {}

    record Fused(Long chunkId, double score) {}

    // settingId: 계약(#44)에 있는 검색 설정. 지금은 설정 형식이 미정이라 쓰지 않음 (위 shortcut)
    public SearchResult search(Long knowledgeVersionId, Long settingId, String query) {
        // 의미 검색 실패(임베딩 장애 등)는 그대로 던짐 → 키워드만으로 조용히 답하지 않고 RagAnswerService가 ERROR로 처리
        List<SearchHit> dense = denseRetriever.search(knowledgeVersionId, query, CANDIDATES);
        List<SearchHit> sparse = sparseRetriever.search(knowledgeVersionId, query, CANDIDATES);
        List<Fused> top = fuse(dense, sparse, RRF_K, TOP_K);
        if (top.isEmpty()) {
            return new SearchResult(List.of(), false);
        }

        // 본문을 한 번에 읽음. 버전 조건이 같이 걸려 소유권을 다시 확인하는 셈 (상세설계 8장)
        Map<Long, Chunk> chunks = chunkRepository
            .findByKnowledgeVersionIdAndIdIn(knowledgeVersionId, top.stream().map(Fused::chunkId).toList())
            .stream().collect(Collectors.toMap(Chunk::getId, Function.identity()));
        List<RetrievedChunk> result = new ArrayList<>(top.size());
        for (Fused f : top) {
            Chunk c = chunks.get(f.chunkId());
            if (c != null) {
                result.add(new RetrievedChunk(c.getId(), c.getHeadingPath(), c.getContent(), c.getPageStart(), c.getPageEnd(), f.score()));
            }
        }
        double max = maxDenseScore(result, dense);
        if (max < MIN_DENSE_SCORE) {
            // 질문 원문은 남기지 않음 (숫자만)
            log.info("근거 부족으로 FALLBACK (version {}, 최고 코사인 {})", knowledgeVersionId, max);
        }
        return new SearchResult(result, max >= MIN_DENSE_SCORE);
    }

    // RRF: 점수 = Σ 1/(k + 순위), 한쪽에만 나오면 그쪽 항만 (가중치 1:1)
    // 두 검색 모두 위에 나온 청크가 가장 위로. 같은 점수면 id 순 → 같은 질문이면 항상 같은 결과
    static List<Fused> fuse(List<SearchHit> dense, List<SearchHit> sparse, int k, int topK) {
        Map<Long, Double> scores = new HashMap<>();
        for (SearchHit hit : dense) {
            scores.merge(hit.chunkId(), 1.0 / (k + hit.rank()), Double::sum);
        }
        for (SearchHit hit : sparse) {
            scores.merge(hit.chunkId(), 1.0 / (k + hit.rank()), Double::sum);
        }
        return scores.entrySet().stream()
            .map(e -> new Fused(e.getKey(), e.getValue()))
            .sorted(Comparator.comparingDouble(Fused::score).reversed().thenComparing(Fused::chunkId))
            .limit(topK)
            .toList();
    }

    // 순위 융합 점수만으로 판단하지 않음(상세설계 8장) → 최종 청크 중 의미 검색 점수(코사인)의 최댓값
    // 키워드 검색에만 걸린 청크는 코사인이 없어 빼고, 하나도 없으면 -1 (= 근거 부족)
    static double maxDenseScore(List<RetrievedChunk> result, List<SearchHit> dense) {
        Map<Long, Double> denseScore = dense.stream().collect(Collectors.toMap(SearchHit::chunkId, SearchHit::score));
        return result.stream()
            .map(c -> denseScore.get(c.chunkId()))
            .filter(Objects::nonNull)
            .mapToDouble(Double::doubleValue).max().orElse(-1.0);
    }
}
