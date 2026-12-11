package com.ragdesk.platform.notification.dto;

import java.util.List;

// API-09-01 응답: 공통 목록 형식(items, nextCursor) + unreadCount (api.md API-09-01)
public record NotificationListView(
        List<NotificationView> items,
        String nextCursor,
        long unreadCount
) {
}
