package com.ragdesk.platform.knowledge.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.List;

@Entity
@Table(name = "test_questions")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TestQuestion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long submissionId;

    @Column(nullable = false, columnDefinition = "text")
    private String text;

    @Column(nullable = false)
    private Long authorId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private TestQuestionKind kind;

    @Column(nullable = false)
    private boolean enabled;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "json")
    private List<Integer> expectedPages;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private TestQuestion(Long submissionId, Long authorId, String text, TestQuestionKind kind,
                         boolean enabled, List<Integer> expectedPages, Instant now) {
        this.submissionId = submissionId;
        this.authorId = authorId;
        this.text = text;
        this.kind = kind;
        this.enabled = enabled;
        this.expectedPages = expectedPages;
        this.createdAt = now;
    }

    // 고객이 제출할 때 쓴 질문 — 기대 페이지는 운영자가 나중에 지정
    public static TestQuestion customer(Long submissionId, Long authorId, String text, Instant now) {
        return new TestQuestion(submissionId, authorId, text, TestQuestionKind.CUSTOMER, true,
            null, now);
    }
}
