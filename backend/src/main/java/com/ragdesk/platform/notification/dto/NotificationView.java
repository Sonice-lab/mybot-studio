package com.ragdesk.platform.notification.dto;

import com.ragdesk.platform.notification.entity.Notification;

import java.time.Instant;

// 알림 1건 (api.md 14.8)
// - title은 두지 않음: 프론트가 type으로 제목을 표시 (안 A, 2026-12-08 결정)
// - message = DB summary
// - id·resourceId는 문자열 (conventions.md 6장: BIGINT ID는 JSON 문자열)
// - readAt이 null이면 미확인
public record NotificationView(
        String id,
        String type,
        String message,
        String resourceType,
        String resourceId,
        Instant createdAt,
        Instant readAt
) {
    public static NotificationView from(Notification n) {
        return new NotificationView(
                String.valueOf(n.getId()),
                n.getType().name(),
                n.getSummary(),
                n.getTargetType().name(),
                String.valueOf(n.getTargetId()),
                n.getCreatedAt(),
                n.getReadAt()
        );
    }
}
