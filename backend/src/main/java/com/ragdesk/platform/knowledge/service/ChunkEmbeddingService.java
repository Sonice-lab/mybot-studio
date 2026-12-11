package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.external.ai.EmbeddingClient;
import com.ragdesk.platform.knowledge.chunk.ChunkDraft;
import com.ragdesk.platform.knowledge.entity.Chunk;
import com.ragdesk.platform.knowledge.repository.ChunkRepository;
import com.ragdesk.platform.knowledge.repository.KnowledgeVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

// 청크 → 임베딩 → chunks 저장 (#44). GenerationWorker가 청킹 다음에 한 줄로 부름
// 트랜잭션 없음: 임베딩은 외부 호출이라 DB 트랜잭션 밖에서, 저장은 saveAll 자체 트랜잭션으로 한 번에
@Service
@RequiredArgsConstructor
public class ChunkEmbeddingService {

    // 임베딩 결과가 이상함(개수·차원이 다름, NaN·0벡터) → generation_runs.error_code
    public static final String EMBEDDING_INVALID = "EMBEDDING_INVALID";
    static final String EMBEDDING_NOT_READY = "EMBEDDING_CLIENT_NOT_READY";

    // shortcut: prod용 실제 임베딩(#12)이 아직 없어 기동이 깨지지 않게 선택 주입. #12 머지 후 EmbeddingClient 직접 주입으로
    private final ObjectProvider<EmbeddingClient> embeddingClient;
    private final ChunkRepository chunkRepository;
    private final KnowledgeVersionRepository knowledgeVersionRepository;
    private final Clock clock;

    public List<Chunk> embedAndSave(Long knowledgeVersionId, List<ChunkDraft> drafts) {
        if (drafts.isEmpty()) {
            return List.of(); // 빈 목록으로 외부 호출하지 않음
        }
        EmbeddingClient client = embeddingClient.getIfAvailable();
        if (client == null) {
            throw new GenerationFailure(EMBEDDING_NOT_READY);
        }
        int dimension = knowledgeVersionRepository.findById(knowledgeVersionId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND))
            .getDimension();

        // 1) 한 번에(배치) 호출: 청크마다 부르면 느리고 비용 한도에 걸리기 쉬움
        List<float[]> vectors = client.embedDocuments(drafts.stream().map(ChunkEmbeddingService::inputOf).toList());

        // 2) 개수가 다르면 어느 벡터가 어느 청크 것인지 알 수 없음
        if (vectors.size() != drafts.size()) {
            throw new GenerationFailure(EMBEDDING_INVALID);
        }
        Instant now = clock.instant();
        List<Chunk> chunks = new ArrayList<>(drafts.size());
        for (int i = 0; i < drafts.size(); i++) {
            float[] vector = vectors.get(i);
            // 3) 차원이 버전 기록과 다르면 검색 때 질문 벡터와 비교할 수 없음
            if (vector == null || vector.length != dimension) {
                throw new GenerationFailure(EMBEDDING_INVALID);
            }
            try {
                chunks.add(Chunk.of(knowledgeVersionId, drafts.get(i), vector, now));
            } catch (IllegalArgumentException e) { // NaN·무한대·0벡터 (EmbeddingCodec)
                throw new GenerationFailure(EMBEDDING_INVALID);
            }
        }
        // 4) 다 검사한 뒤에 한꺼번에 저장 → 중간에 실패하면 하나도 저장되지 않음
        return chunkRepository.saveAll(chunks);
    }

    // 임베딩 입력 = 제목 경로 + 본문 (상세설계 7장). 제목이 있어야 "환불" 같은 짧은 본문도 맥락이 생김
    static String inputOf(ChunkDraft draft) {
        if (draft.headingPath().isBlank()) {
            return draft.content();
        }
        return draft.headingPath() + "\n" + draft.content();
    }
}
