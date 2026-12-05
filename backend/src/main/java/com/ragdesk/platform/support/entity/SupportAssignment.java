package com.ragdesk.platform.support.entity;

import com.ragdesk.platform.account.entity.Member;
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

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "from_admin_id")
    private Member fromAdmin; // 이관 전 담당자

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "to_admin_id", nullable = false)
    private Member toAdmin; // 이관할 담당자

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "actor_id", nullable = false)
    private Member actor; // 실행 운영자

    @Column(length = 500)
    private String reason;

    @Column(nullable = false)
    private boolean forced; // 강제 이관 여부

    @Builder(builderMethodName = "createFirstAdmin") // 최초 배정용 생성자
    private SupportAssignment (SupportRoom room, Member admin, Instant now) {
        this.room = room;
        this.toAdmin = admin;
        this.actor = this.toAdmin;
        this.createdAt = now;
    }

}
