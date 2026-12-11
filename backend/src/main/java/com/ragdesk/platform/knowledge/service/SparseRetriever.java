package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.knowledge.repository.ChunkRepository;
import com.ragdesk.platform.knowledge.repository.ChunkRepository.SparseRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

// 키워드 검색 (#44, 상세설계 8장). 조항 번호·고유명사처럼 정확한 단어에 강함
// 의미 검색(DenseRetriever) 결과와 순위만 섞으므로(RRF) 점수 크기는 쓰지 않고 순위가 중요
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SparseRetriever {

    private final ChunkRepository chunkRepository;

    // rank는 1부터 (RRF 공식 1/(k+rank)에 그대로 씀)
    public record Hit(Long chunkId, double score, int rank) {}

    public List<Hit> search(Long knowledgeVersionId, String query, int limit) {
        if (query == null || query.isBlank()) {
            return List.of(); // 빈 질문은 검색할 단어가 없음
        }
        // 1글자 질문은 ngram(2글자 단위)이 만들어지지 않아 MySQL이 알아서 0건을 줌 → 따로 막지 않음
        List<SparseRow> rows = chunkRepository.searchFullText(knowledgeVersionId, query.strip(), limit);
        List<Hit> hits = new ArrayList<>(rows.size());
        for (SparseRow row : rows) {
            // 소유권 재확인 (상세설계 8장): SQL 조건이 빠지는 실수가 생겨도 다른 버전 청크는 버림
            if (!knowledgeVersionId.equals(row.getKnowledgeVersionId())) {
                continue;
            }
            hits.add(new Hit(row.getId(), row.getScore(), hits.size() + 1));
        }
        return hits;
    }
}
