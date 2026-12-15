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
import java.util.List;

// 자동 테스트 실행 1건 (#45, 상세설계 7장)
// 실행 상태(status)와 합격 여부(passed)는 따로 둠: 끝까지 돌았지만 불합격이면 SUCCEEDED + passed=false
@Entity
@Table(name = "test_runs")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class TestRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long jobId;

    @Column(nullable = false)
    private Long knowledgeVersionId; // 테스트할 후보 지식 버전

    @Column(nullable = false)
    private Long settingId; // 테스트할 후보 설정

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    private TestRunStatus status;

    @Column(nullable = false)
    private int questionRevision; // 시작 시점의 제출본 질문 버전 (질문이 바뀌면 이 결과는 승인 근거가 아님)

    // 시작 시점의 질문 묶음. 실행 중 질문이 수정돼도 이 목록으로 채점함
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "json")
    private List<QuestionSnapshot> questionSetSnapshot;

    // QUEUED·RUNNING이면 1, 끝나면 null → UNIQUE(job_id, running_slot)이 "작업당 진행 중 실행 1건"을 지킴
    private Integer runningSlot;

    private Boolean passed; // null = 아직 모름 또는 실행 실패

    @Column(nullable = false)
    private int customerTotal;

    @Column(nullable = false)
    private int customerPass;

    @Column(nullable = false)
    private int outsidePass;

    @Column(nullable = false)
    private int failedPages; // 추출 실패 페이지 (10% 기준)

    @Column(nullable = false)
    private int totalPages;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    // 질문 1개의 시작 시점 모습. 범위 밖 질문은 expectedPages가 null
    public record QuestionSnapshot(Long questionId, TestQuestionKind kind, String text, List<Integer> expectedPages) {}

    @Builder
    private TestRun(Long jobId, Long knowledgeVersionId, Long settingId, int questionRevision,
                    List<QuestionSnapshot> questionSetSnapshot, int failedPages, int totalPages, Instant now) {
        this.jobId = jobId;
        this.knowledgeVersionId = knowledgeVersionId;
        this.settingId = settingId;
        this.questionRevision = questionRevision;
        this.questionSetSnapshot = questionSetSnapshot;
        this.failedPages = failedPages;
        this.totalPages = totalPages;
        this.status = TestRunStatus.QUEUED;
        this.runningSlot = 1;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void start(Instant now) {
        if (this.status != TestRunStatus.QUEUED) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        this.status = TestRunStatus.RUNNING;
        this.updatedAt = now;
    }

    // 끝까지 채점함. 합격 여부는 집계 결과로 받음
    public void complete(int customerTotal, int customerPass, int outsidePass, boolean passed, Instant now) {
        if (this.status != TestRunStatus.RUNNING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        this.status = TestRunStatus.SUCCEEDED;
        this.customerTotal = customerTotal;
        this.customerPass = customerPass;
        this.outsidePass = outsidePass;
        this.passed = passed;
        this.runningSlot = null;
        this.updatedAt = now;
    }

    // 검색 오류·재기동 복구 등으로 끝내지 못함. 시작 전(QUEUED)에도 실패 처리할 수 있음
    public void fail(Instant now) {
        if (this.status != TestRunStatus.QUEUED && this.status != TestRunStatus.RUNNING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        this.status = TestRunStatus.FAILED;
        this.passed = null;
        this.runningSlot = null;
        this.updatedAt = now;
    }
}
