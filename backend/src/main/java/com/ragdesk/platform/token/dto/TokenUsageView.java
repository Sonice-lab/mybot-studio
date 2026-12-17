package com.ragdesk.platform.token.dto;

import java.time.LocalDate;
import java.util.List;

// 일별 토큰 사용량 (#71, F-TOK-006). 날짜는 KST 달력 기준, 사용량은 확정 차감 원장(CONFIRM) 합
// days에는 사용량이 0인 날도 모두 들어감 (오래된 날부터, 오늘 포함)
public record TokenUsageView(LocalDate from, LocalDate to, long total, List<DailyUsage> days) {

    public record DailyUsage(LocalDate date, long used) {
    }
}
