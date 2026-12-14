package com.ragdesk.platform.knowledge.repository;

import com.ragdesk.platform.knowledge.entity.Chunk;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ChunkRepository extends JpaRepository<Chunk, Long> {

    // 검색으로 고른 청크의 본문 조회. 버전 조건을 같이 걸어 다른 버전 청크는 id가 섞여 와도 안 나옴
    List<Chunk> findByKnowledgeVersionIdAndIdIn(Long knowledgeVersionId, List<Long> ids);

    // 키워드 검색 (FULLTEXT ngram). 버전 조건을 SQL에 고정해 다른 고객 청크가 섞이지 않게 함
    // NATURAL LANGUAGE 모드: + - * " 같은 문자를 연산자로 해석하지 않아 질문을 그대로 넣어도 안전
    @Query(value = """
            select c.id as id, c.knowledge_version_id as knowledgeVersionId,
                   match(c.content) against(:query in natural language mode) as score
            from chunks c
            where c.knowledge_version_id = :versionId
              and match(c.content) against(:query in natural language mode)
            order by score desc, c.id
            limit :limit
        """, nativeQuery = true)
    List<SparseRow> searchFullText(@Param("versionId") Long versionId, @Param("query") String query, @Param("limit") int limit);

    // 의미 검색용: 한 버전의 청크 벡터만 (본문은 안 읽음)
    @Query("""
            select c.id as id, c.knowledgeVersionId as knowledgeVersionId, c.embedding as embedding
            from Chunk c where c.knowledgeVersionId = :versionId order by c.id
        """)
    List<VectorRow> findVectors(@Param("versionId") Long versionId);

    interface VectorRow {
        Long getId();
        Long getKnowledgeVersionId();
        byte[] getEmbedding();
    }

    interface SparseRow {
        Long getId();
        Long getKnowledgeVersionId();
        Double getScore();
    }
}
