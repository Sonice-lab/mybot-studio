package com.ragdesk.platform.knowledge.entity;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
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

    // 운영자가 지정하는 범위 밖 질문 — 기대 페이지 없음
    public static TestQuestion outside(Long submissionId, Long authorId, String text, Instant now) {
        return new TestQuestion(submissionId, authorId, text, TestQuestionKind.OUTSIDE, true,
            null, now);
    }

    // 운영자가 기대 페이지를 지정 (1부터, 1개 이상)
    public void changeExpectedPages(List<Integer> pages, int pageCount) {
        if (pages == null || pages.isEmpty()) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
        for (Integer p : pages) {
            if (p == null || p < 1 || p > pageCount) {
                throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
            }
        }
        this.expectedPages = pages;
    }

    public void changeText(String text){
        if (text == null || text.isBlank()){
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
        this.text = text;
    }

    public void changeEnabled(boolean on){
        this.enabled = on;
    }


}
