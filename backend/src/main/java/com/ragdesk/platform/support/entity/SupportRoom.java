package com.ragdesk.platform.support.entity;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;

// support_rooms 테이블 — 담당 #40. 채울 때 @Entity 추가 (빈 클래스에 붙이면 ddl-auto: validate에서 기동 실패)
@Entity
@NoArgsConstructor
@Getter
@Table(name = "support_rooms")
public class SupportRoom {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "workspace_id", nullable = false)
    private Long workspaceId;

    @Column(name = "bot_id", unique = true)
    private Long botId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 16)
    private SupportRoomType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private SupportRoomStatus status;

    @Column(name = "assigned_admin_id")
    private Long assignedAdminId; // 담당 운영자
    @Column(name = "assigned_at")
    private Instant assignedAt; // 담당자 배정 시각
    @Column(name = "last_admin_action_at")
    private  Instant lastAdminActionAt; // 담당자 마지막 활성화 시각 -> 이관 기준

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt; // 채팅방 생성 시각
    @Column(name = "last_activity_at", nullable = false)
    private Instant lastActivityAt; // 마지막 활성 시각

    @Column(name = "next_seq", nullable = false)
    private long nextSeq;

    @Builder
    private SupportRoom(Long workspaceId, Long botId, SupportRoomType type, Instant now) {
        this.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId");
        this.type = Objects.requireNonNull(type, "type");

        if (type == SupportRoomType.PRODUCTION) {
            Objects.requireNonNull(botId, "제작방에는 botId가 필요합니다.");
        } else if (type == SupportRoomType.GENERAL && botId != null) {
            throw new IllegalArgumentException("일반 문의방에는 botId를 지정할 수 없습니다.");
        }

        this.botId = botId;
        this.status = SupportRoomStatus.OPEN;
        this.createdAt = Objects.requireNonNull(now, "now");
        this.lastActivityAt = this.createdAt;
        this.nextSeq = 1L;
    }

    // AI 챗봇 문의방 생성 메서드
    public static SupportRoom createProductionRoom(Long workspaceId, Long botId, Instant now) {
        return SupportRoom.builder()
            .workspaceId(workspaceId)
            .botId(botId)
            .type(SupportRoomType.PRODUCTION)
            .now(now)
            .build();
    }

    // 일반 문의방 생성 메서드
    public static SupportRoom createGeneralInquiryRoom(Long workspaceId, Instant now) {
        return SupportRoom.builder()
            .workspaceId(workspaceId)
            .type(SupportRoomType.GENERAL)
            .now(now)
            .build();
    }

    public void assignAdmin(Long adminId, Instant now) {
        this.assignedAdminId = adminId;
        this.assignedAt = now;
    }

    public long recordMessage(Instant now, boolean sentByAdmin) {
        long seq = this.nextSeq;
        this.nextSeq++;

        if (now.isAfter(this.lastActivityAt)) {
            this.lastActivityAt = now;
        }

        if (sentByAdmin) {
            this.lastAdminActionAt = now;
        }

        return seq;
    }

    // 조작 시각 갱신 메서드
    public void recordAdminAction(Instant now) {
        this.lastAdminActionAt = now;
    }
}
