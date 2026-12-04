package com.ragdesk.platform.notification.service;

// 알림이 가리키는 대상 (종류 + 대상 ID). DB notifications.target_type, target_id에 저장됨
// 예) new NotificationTarget(NotificationTargetType.QUOTE, quoteId)
public record NotificationTarget(NotificationTargetType type, Long id) {

    public NotificationTarget {
        if (type == null || id == null) {
            throw new IllegalArgumentException("알림 대상의 종류와 ID는 필수입니다");
        }
    }

}
