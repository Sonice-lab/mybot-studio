package com.ragdesk.platform.knowledge.entity;

import com.ragdesk.platform.knowledge.chunk.ChunkDraft;
import com.ragdesk.platform.knowledge.embedding.EmbeddingCodec;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

// chunks 테이블 (#44). 청크 글 + 임베딩 벡터. 한 번 저장하면 바뀌지 않음 (updated_at 없음)
@Entity
@Table(name = "chunks")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Chunk {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long knowledgeVersionId;

    // 버전 안에서 청크 순서 (버전+순서 UNIQUE)
    @Column(nullable = false)
    private int ordinal;

    @Column(nullable = false)
    private int pageStart;

    @Column(nullable = false)
    private int pageEnd;

    @Column(nullable = false, columnDefinition = "text")
    private String headingPath;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    // float32 벡터를 바이트로 바꿔 저장 (EmbeddingCodec). 읽을 때는 EmbeddingCodec.toFloats
    @Column(nullable = false, columnDefinition = "blob")
    private byte[] embedding;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Chunk(Long knowledgeVersionId, ChunkDraft draft, byte[] embedding, Instant now) {
        this.knowledgeVersionId = knowledgeVersionId;
        this.ordinal = draft.ordinal();
        this.pageStart = draft.pageStart();
        this.pageEnd = draft.pageEnd();
        this.headingPath = draft.headingPath();
        this.content = draft.content();
        this.embedding = embedding;
        this.createdAt = now;
    }

    // 청킹 결과 + 그 청크의 임베딩 → 저장할 청크. NaN·0벡터는 여기서 거절됨 (EmbeddingCodec)
    public static Chunk of(Long knowledgeVersionId, ChunkDraft draft, float[] vector, Instant now) {
        return new Chunk(knowledgeVersionId, draft, EmbeddingCodec.toBytes(vector), now);
    }
}
