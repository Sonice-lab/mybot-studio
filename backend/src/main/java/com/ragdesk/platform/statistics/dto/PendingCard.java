package com.ragdesk.platform.statistics.dto;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

// O01 대기 업무 카드 ↔ 세는 상태 (제작 상태는 이수현 님 확인 전 제안 값, #32 댓글)
// 상태 이름은 문자열: 다른 모듈 enum을 메인 코드에서 import하지 않음 (테스트에서 ProductionJobStatus와 대조)
public enum PendingCard {

    NEW_APPLICATION(Source.JOB, List.of("CONSULTING")),
    MATERIAL_REVIEW(Source.JOB, List.of("REVIEWING")),
    GENERATION_FAILED(Source.JOB, List.of("GENERATION_FAILED", "TEST_FAILED")),
    INSPECTION(Source.JOB, List.of("INSPECTION")),
    REFUND_PENDING(Source.REFUND, List.of("REQUESTED"));

    public enum Source { JOB, REFUND }

    private final Source source;
    private final List<String> statuses;

    PendingCard(Source source, List<String> statuses) {
        this.source = source;
        this.statuses = statuses;
    }

    public Source source() {
        return source;
    }

    public List<String> statuses() {
        return statuses;
    }

    // 해당 출처의 모든 대기 상태 (SQL IN 조건용)
    public static List<String> statusesOf(Source source) {
        return Arrays.stream(values())
            .filter(card -> card.source == source)
            .flatMap(card -> card.statuses.stream())
            .toList();
    }

    public static Optional<PendingCard> of(Source source, String status) {
        return Arrays.stream(values())
            .filter(card -> card.source == source && card.statuses.contains(status))
            .findFirst();
    }
}
