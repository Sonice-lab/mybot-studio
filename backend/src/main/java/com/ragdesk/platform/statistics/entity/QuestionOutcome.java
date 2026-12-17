package com.ragdesk.platform.statistics.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

// 방문자 질문 1건의 결과 (#49, ERD 4.26). 질문·답변 원문은 저장하지 않음 (SEC-11)
// 챗봇+requestKey당 1건 (UK). created_at·updated_at은 DB 기본값이라 매핑하지 않음
@Entity
@Table(name = "question_outcomes")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class QuestionOutcome {

    // 통계 집계 기준 (BR-STAT-01): 네 가지 모두 질문 수에 포함, 차감은 ANSWERED만
    public enum Outcome { ANSWERED, FALLBACK, INSUFFICIENT_TOKEN, ERROR }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long botId;

    @Column(nullable = false, length = 64)
    private String requestKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    private Outcome outcome;

    private Long knowledgeVersionId; // 답변에 쓴 활성 지식 (예약 때 고정한 값)

    private Long settingId;

    @Column(nullable = false)
    private Instant finishedAt;

    public QuestionOutcome(Long botId, String requestKey, Outcome outcome,
                           Long knowledgeVersionId, Long settingId, Instant finishedAt) {
        this.botId = botId;
        this.requestKey = requestKey;
        this.outcome = outcome;
        this.knowledgeVersionId = knowledgeVersionId;
        this.settingId = settingId;
        this.finishedAt = finishedAt;
    }
}
