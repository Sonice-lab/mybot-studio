package com.ragdesk.platform.support.entity;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

// support_assignments 테이블 — 담당 #40. 채울 때 @Entity 추가 (빈 클래스에 붙이면 ddl-auto: validate에서 기동 실패)
@Entity
@NoArgsConstructor
@Getter
@Table(name = "support_assignments")
public class SupportAssignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "room_id", nullable = false)
    private SupportRoom room;

    @Column(name = "from_admin_id")
    private Long fromAdminId;

    @Column(name = "to_admin_id", nullable = false)
    private Long toAdminId;

    @Column(name = "actor_id", nullable = false)
    private Long actorId;

    @Column(length = 500)
    private String reason;

    @Column(nullable = false)
    private boolean forced; // 강제 이관 여부

    @Builder(builderMethodName = "createFirstAdmin")
    private SupportAssignment(SupportRoom room, Long adminId, Instant now) {
        this.room = room;
        this.toAdminId = adminId;
        this.actorId = adminId;
        this.createdAt = now;
    }

}
