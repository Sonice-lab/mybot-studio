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
@Table(name = "generation_runs")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class GenerationRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long jobId;

    @Column(nullable = false)
    private Long knowledgeVersionId;

    @Column(nullable = false)
    private int attempt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    private GenerationRunStatus status;


    private Instant startedAt;

    private Instant endedAt;

    @Column(length = 64)
    private String errorCode;

    private Integer runningSlot;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Builder
    private GenerationRun(Long jobId, Long knowledgeVersionId,int attempt, Instant now) {
        this.jobId = jobId;
        this.knowledgeVersionId = knowledgeVersionId;
        this.status = GenerationRunStatus.QUEUED;
        this.attempt = attempt;
        this.runningSlot = 1;
        this.createdAt = now;
    }

    public void start(Instant now){
        if (this.status != GenerationRunStatus.QUEUED){
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        this.status = GenerationRunStatus.RUNNING;
        this.startedAt = now;
    }

    public void succeed(Instant now) {
        if (this.status != GenerationRunStatus.RUNNING){
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        this.status = GenerationRunStatus.SUCCEEDED;
        this.endedAt = now;
        this.runningSlot = null;
    }

    public void fail(String errorCode, Instant now) {
        if (this.status != GenerationRunStatus.RUNNING){
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        this.status = GenerationRunStatus.FAILED;
        this.errorCode = errorCode;
        this.endedAt = now;
        this.runningSlot = null;
    }

    // 시작도 못 하고 끝냄: QUEUED → FAILED (작업이 환불 중이라 생성할 수 없을 때 등)
    public void reject(String errorCode, Instant now) {
        if (this.status != GenerationRunStatus.QUEUED){
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        this.status = GenerationRunStatus.FAILED;
        this.errorCode = errorCode;
        this.endedAt = now;
        this.runningSlot = null;
    }
}
