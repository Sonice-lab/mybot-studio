package com.ragdesk.platform.knowledge.entity;

// 질문 1개 판정 이유 (#45, 상세설계 7장 3번)
public enum TestReasonCode {
    EXPECTED_PAGE_MATCH, // 고객 질문: 기대 페이지가 검색 결과에 있음 (통과)
    EXPECTED_PAGE_MISSING, // 고객 질문: 근거는 있지만 기대 페이지가 없음
    INSUFFICIENT_EVIDENCE, // 고객 질문: 근거 부족으로 FALLBACK
    OUTSIDE_FALLBACK, // 범위 밖 질문: 근거 부족이거나 AI가 거절함 (통과)
    OUTSIDE_NOT_FALLBACK, // 범위 밖 질문: 거절하지 않고 답함
    SEARCH_ERROR, // 검색 중 오류
    LLM_ERROR // 범위 밖 질문: AI 답변 중 오류 (거절로 치지 않음)
}
