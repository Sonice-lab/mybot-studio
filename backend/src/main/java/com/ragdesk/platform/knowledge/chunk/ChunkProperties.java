package com.ragdesk.platform.knowledge.chunk;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

// 청킹 설정 (application.yml의 rag.chunk). #42가 지식 버전 chunk_config에 기록
@ConfigurationProperties("rag.chunk")
public record ChunkProperties(int size, int overlap) {

    public ChunkProperties{
        if (size < 1 || overlap < 0 || overlap >= size){
            throw new IllegalArgumentException("rag.chunk: size > overlap >= 0 이어야 합니다 ");
        }
    }
}
