package com.ragdesk.platform.knowledge.chunk;

// 청킹 결과 1개. DB 저장은 임베딩(#44)과 함께 (chunks.embedding이 NOT NULL)
public record ChunkDraft(int ordinal, String headingPath, int pageStart, int pageEnd, String content) {}
