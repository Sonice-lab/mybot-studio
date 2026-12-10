package com.ragdesk.platform.statistics.dto;

import java.time.Instant;

// O01 최근 대기 업무 한 줄. 화면은 card + targetId로 해당 목록(O02 제작·O08 환불)으로 이동
// targetId: BIGINT는 문자열 (conventions 6장)
public record PendingWorkItem(PendingCard card, String targetId, String status, Instant createdAt) {}
