package com.ragdesk.platform.notification.entity;

import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

// notifications 테이블 (ERD 4.30, 테이블은 V2__p0_schema.sql)
// 저장은 NotificationRepository.insertOnce(중복 무시 SQL), 확인 처리는 markRead(일괄 UPDATE)로만 함
// 그래서 엔티티는 읽기 전용: 생성 메서드·변경 메서드를 두지 않음
@Table(name = "notifications")
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Column(nullable = false, updatable = false)
    private Long memberId;

    // UK(member_id, event_key): 같은 받는 사람 + 같은 eventKey는 1건만
    @Column(nullable = false, updatable = false, length = 160)
    private String eventKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 64)
    private NotificationType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 32)
    private NotificationTargetType targetType;

    @Column(nullable = false, updatable = false)
    private Long targetId;

    // 처음 확인한 시각. null이면 미확인. 한 번 기록되면 바뀌지 않음
    private Instant readAt;

    @Column(nullable = false, updatable = false, length = 500)
    private String summary;
}
