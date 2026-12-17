package com.ragdesk.platform.knowledge.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.List;

// 자동 테스트의 질문 1개 판정 결과 (#45, 상세설계 7장)
// 한 번 저장하면 고치지 않음 (updated_at 없음)
@Entity
@Table(name = "test_results")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class TestResult {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long testRunId;

    @Column(nullable = false)
    private Long questionId;

    @Column(nullable = false, columnDefinition = "text")
    private String questionSnapshot; // 채점에 쓴 질문 글

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 64)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    private TestReasonCode reasonCode;

    // 채점에 쓴 기대 페이지. 범위 밖 질문은 null
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "json")
    private List<Integer> expectedPagesSnapshot;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    private TestQuestionKind kind;

    @Column(nullable = false)
    private boolean passed;

    // 검색으로 찾은 근거. 검색 오류면 null
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "json")
    private List<Evidence> evidence;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    // 근거 청크 1개 (운영자 검수 화면용, 본문은 넣지 않음)
    public record Evidence(Long chunkId, int pageStart, int pageEnd, double score) {}

    @Builder
    private TestResult(Long testRunId, Long questionId, String questionSnapshot, TestReasonCode reasonCode,
                       List<Integer> expectedPagesSnapshot, TestQuestionKind kind, boolean passed,
                       List<Evidence> evidence, Instant now) {
        this.testRunId = testRunId;
        this.questionId = questionId;
        this.questionSnapshot = questionSnapshot;
        this.reasonCode = reasonCode;
        this.expectedPagesSnapshot = expectedPagesSnapshot;
        this.kind = kind;
        this.passed = passed;
        this.evidence = evidence;
        this.createdAt = now;
    }
}
