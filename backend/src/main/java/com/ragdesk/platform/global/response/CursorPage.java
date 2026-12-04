package com.ragdesk.platform.global.response;

import java.util.List;

// 목록 응답 공통 형식: {"items": [...], "nextCursor": "..." 또는 null} (api.md 2장)
public record CursorPage<T>(List<T> items, String nextCursor) {

    public static <T> CursorPage<T> of(List<T> items) {
        return new CursorPage<>(items, null);
    }
}
