package com.ragdesk.platform.statistics.dto;

// O01 대기 업무 카드별 개수 (API-09-06 counts)
public record PendingCounts(
    long newApplication,     // 신규 신청
    long materialReview,     // 자료 검토
    long generationFailed,   // 생성 실패 (생성·테스트 실패 합계)
    long inspection,         // 검수
    long refundPending       // 환불 대기
) {}
