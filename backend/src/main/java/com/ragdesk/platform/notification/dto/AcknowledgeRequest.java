package com.ragdesk.platform.notification.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

// API-09-03 요청: {ids:[string]} — 화면에 실제 표시된 본인 알림 ID
// - 한 번에 최대 100개 (목록 limit 최대값과 같음)
// - 각 ID는 양의 정수 문자열, 최대 18자리 (Long 범위 안). 아니면 400 VALIDATION_FAILED
public record AcknowledgeRequest(
        @NotNull
        @Size(max = 100)
        List<@NotNull @Pattern(regexp = "[1-9][0-9]{0,17}") String> ids
) {
    public List<Long> idsAsLong() {
        return ids.stream().map(Long::valueOf).distinct().toList();
    }
}
