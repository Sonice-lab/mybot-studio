package com.ragdesk.platform.knowledge.entity;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(name = "knowledge_versions")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class KnowledgeVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long botId;

    @Column(nullable = false)
    private Long submissionId;

    @Column(nullable = false)
    private int version;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    private KnowledgeVersionStatus status;

    @Column(nullable = false, length = 100)
    private String embeddingModel;

    @Column(nullable = false)
    private int dimension;

    @Column(nullable = false, columnDefinition = "json")
    @JdbcTypeCode(SqlTypes.JSON)
    private String chunkConfig;

    @Column(nullable = false)
    private int failedPages;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Builder
    private KnowledgeVersion(Long botId, Long submissionId, int version, String embeddingModel, int dimension, String chunkConfig, Instant now) {
        this.botId = botId;
        this.submissionId = submissionId;
        this.version = version;
        this.status = KnowledgeVersionStatus.BUILDING;
        this.embeddingModel = embeddingModel;
        this.dimension = dimension;
        this.chunkConfig = chunkConfig;
        this.createdAt = now;
    }

    public void markReady(int failedPages) {
        if (this.status != KnowledgeVersionStatus.BUILDING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        this.status = KnowledgeVersionStatus.READY;
        this.failedPages = failedPages;
    }

    public void markFailed() {
        if (this.status != KnowledgeVersionStatus.BUILDING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        this.status = KnowledgeVersionStatus.FAILED;
    }

    public void retire() {
        if (this.status != KnowledgeVersionStatus.READY) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        this.status = KnowledgeVersionStatus.RETIRED;
    }
}
