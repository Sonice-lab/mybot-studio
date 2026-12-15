package com.ragdesk.platform.knowledge.dto;

import com.ragdesk.platform.knowledge.service.RagAnswerService.Outcome;

import java.util.List;

// API-05-07 검수 답변. sources는 운영자 검수 전용 (방문자 응답에는 없음, API 명세 14장 sources)
// ANSWERED만 answer·sources가 있음. FALLBACK·ERROR는 reason(판정 사유 코드)만
public record InspectionAnswerView(Outcome outcome, String answer, String reason, List<Source> sources) {

    // page = 청크 시작 쪽 (API 명세 14장), title = 청크의 제목 경로, excerpt = 본문 앞부분
    public record Source(String chunkId, int page, String title, String excerpt) {}
}
