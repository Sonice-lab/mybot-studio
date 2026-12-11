package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.global.external.ai.EmbeddingClient;
import com.ragdesk.platform.knowledge.embedding.EmbeddingCodec;
import com.ragdesk.platform.knowledge.repository.ChunkRepository;
import com.ragdesk.platform.knowledge.repository.ChunkRepository.VectorRow;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// 의미 검색 (#44, 상세설계 8장). 질문 벡터와 청크 벡터의 코사인 유사도 → 말이 달라도 뜻이 비슷하면 찾음
// 버전의 청크 벡터를 메모리에 올려 Java로 계산 (청크 수가 적어 벡터 DB 없이 충분)
@Service
@RequiredArgsConstructor
public class DenseRetriever {

    // shortcut: 메모리 상한을 "버전 수"로만 둠(청크 수·바이트 기준 아님). #47 측정 후 실제 크기를 보고 조정
    static final int MAX_CACHED_VERSIONS = 20;

    // shortcut: prod용 실제 임베딩(#12)이 아직 없어 기동이 깨지지 않게 선택 주입. #12 머지 후 EmbeddingClient 직접 주입으로
    private final ObjectProvider<EmbeddingClient> embeddingClient;
    private final ChunkRepository chunkRepository;

    // 캐시: (버전, 모델) → 청크 벡터. 저장된 청크는 바뀌지 않아 한 번 읽으면 계속 써도 됨
    // LinkedHashMap 접근 순서 + removeEldestEntry = 가장 오래 안 쓴 버전부터 버림 (LRU)
    private final Map<CacheKey, List<ChunkVector>> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<CacheKey, List<ChunkVector>> eldest) {
            return size() > MAX_CACHED_VERSIONS;
        }
    };

    private record CacheKey(Long versionId, String modelId) {}

    private record ChunkVector(Long chunkId, float[] vector, double norm) {}

    private record Scored(Long chunkId, double score) {}

    public List<SearchHit> search(Long knowledgeVersionId, String query, int limit) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        EmbeddingClient client = embeddingClient.getIfAvailable();
        if (client == null) {
            // 조용히 빈 목록을 주면 키워드 검색만으로 답하게 되어 문제를 못 알아챔 → 예외로 알림
            throw new IllegalStateException("EmbeddingClient 구현이 없습니다 (#12)");
        }
        float[] queryVector = client.embedQuery(query.strip());
        double queryNorm = norm(queryVector);
        if (queryNorm == 0) {
            return List.of(); // 방향이 없는 벡터는 코사인을 계산할 수 없음
        }

        List<Scored> scored = new ArrayList<>();
        for (ChunkVector chunk : vectorsOf(knowledgeVersionId, client.modelId())) {
            // 차원이 다르면 다른 모델로 만든 벡터 → 비교 자체가 의미 없음
            if (chunk.vector().length != queryVector.length) {
                throw new IllegalStateException("질문과 청크의 임베딩 차원이 다릅니다: version " + knowledgeVersionId);
            }
            scored.add(new Scored(chunk.chunkId(), dot(queryVector, chunk.vector()) / (queryNorm * chunk.norm())));
        }
        // 점수 높은 순, 같으면 id 순 → 같은 질문이면 항상 같은 순위
        scored.sort(Comparator.comparingDouble(Scored::score).reversed().thenComparing(Scored::chunkId));

        List<SearchHit> hits = new ArrayList<>(Math.min(limit, scored.size()));
        for (Scored s : scored.subList(0, Math.min(limit, scored.size()))) {
            hits.add(new SearchHit(s.chunkId(), s.score(), hits.size() + 1));
        }
        return hits;
    }

    private List<ChunkVector> vectorsOf(Long versionId, String modelId) {
        CacheKey key = new CacheKey(versionId, modelId);
        synchronized (cache) {
            List<ChunkVector> cached = cache.get(key);
            if (cached != null) {
                return cached;
            }
        }
        List<ChunkVector> loaded = new ArrayList<>();
        for (VectorRow row : chunkRepository.findVectors(versionId)) {
            // 소유권 재확인 (상세설계 8장): 다른 버전 청크가 섞이면 버림
            if (!versionId.equals(row.getKnowledgeVersionId())) {
                continue;
            }
            float[] vector = EmbeddingCodec.toFloats(row.getEmbedding());
            loaded.add(new ChunkVector(row.getId(), vector, norm(vector)));
        }
        // 청크가 아직 없으면(생성 중) 캐시하지 않음 → 저장이 끝난 뒤 다시 읽게
        if (!loaded.isEmpty()) {
            synchronized (cache) {
                cache.put(key, List.copyOf(loaded));
            }
        }
        return loaded;
    }

    private static double dot(float[] a, float[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++) {
            sum += (double) a[i] * b[i];
        }
        return sum;
    }

    private static double norm(float[] v) {
        return Math.sqrt(dot(v, v));
    }
}
