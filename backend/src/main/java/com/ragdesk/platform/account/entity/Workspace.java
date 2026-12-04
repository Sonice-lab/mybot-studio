package com.ragdesk.platform.account.entity;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// workspaces 테이블 (V2__p0_schema.sql, docs/erd.md 4.2) — #26
// 고객 1명당 1개 (UK member_id), 운영자는 없음. 챗봇·상담방·제작 작업이 workspace_id로 여기에 매달림
@Entity
@Table(name = "workspaces")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Workspace {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "member_id", nullable = false, updatable = false)
    private Long memberId;

    private Workspace(Long memberId, Instant now) {
        this.memberId = memberId;
        this.createdAt = now;
        this.updatedAt = now;
    }

    // 저장된 고객에게만 만듦. 필수정보 완료 확인은 ProfileService가 먼저 함
    public static Workspace createFor(Member owner, Instant now) {
        if (owner.getId() == null || !owner.isClient()) {
            throw new IllegalStateException("저장된 고객에게만 워크스페이스를 만들 수 있습니다");
        }
        return new Workspace(owner.getId(), now);
    }

}
