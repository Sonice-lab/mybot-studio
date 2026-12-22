package com.ragdesk.platform.account.entity;

import java.time.Instant;

import com.ragdesk.platform.global.auth.Role;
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

// members 테이블 (V2__p0_schema.sql, docs/erd.md 4.1) — #26
// 구글 issuer+subject로만 식별, 이메일로 계정을 합치거나 권한을 주지 않음
// 시각은 서비스가 Clock에서 꺼내 넘김 (DB 기본값에 맡기지 않음)
@Entity
@Table(name = "members")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Member {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(nullable = false, updatable = false)
    private String issuer;

    @Column(nullable = false, updatable = false)
    private String subject;

    @Column(nullable = false)
    private String email;

    private String name;

    private String phone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MemberStatus status;

    @Column(name = "withdrawal_requested_at")
    private Instant withdrawalRequestedAt;

    @Column(name = "withdrawn_at")
    private Instant withdrawnAt;

    private Member(String issuer, String subject, String email, Role role, MemberStatus status, Instant now) {
        this.issuer = issuer;
        this.subject = subject;
        this.email = email;
        this.role = role;
        this.status = status;
        this.createdAt = now;
        this.updatedAt = now;
    }

    // 처음 보는 구글 계정 → 고객, 필수정보 미입력 (AC-62). 운영자는 이 방법으로 만들지 않음(사전 등록만)
    public static Member newClient(String issuer, String subject, String email, Instant now) {
        return new Member(issuer, subject, email, Role.CLIENT, MemberStatus.PROFILE_REQUIRED, now);
    }

    // 필수정보 입력 완료 → ACTIVE. 워크스페이스 생성은 ProfileService가 같은 트랜잭션에서 함
    // 상태 확인은 서비스가 먼저 하고, 여기서는 잘못된 호출을 막는 마지막 방어만 함
    public void completeProfile(String email, String name, String phone, Instant now) {
        if (role != Role.CLIENT || status != MemberStatus.PROFILE_REQUIRED) {
            throw new IllegalStateException("필수정보를 입력할 수 없는 회원 상태입니다: " + role + "/" + status);
        }
        this.email = email;
        this.name = name;
        this.phone = phone;
        this.status = MemberStatus.ACTIVE;
        this.updatedAt = now;
    }

    // 회원정보 수정 (API-02-07). null인 칸은 그대로 둠. 서비스를 이용 중인 고객만
    // 상태 확인은 서비스가 먼저 하고, 여기서는 잘못된 호출을 막는 마지막 방어만 함
    public void updateProfile(String email, String name, String phone, Instant now) {
        if (role != Role.CLIENT || !status.canUseService()) {
            throw new IllegalStateException("회원정보를 수정할 수 없는 회원 상태입니다: " + role + "/" + status);
        }
        if (email != null) {
            this.email = email;
        }
        if (name != null) {
            this.name = name;
        }
        if (phone != null) {
            this.phone = phone;
        }
        this.updatedAt = now;
    }

    // 탈퇴 신청 (#70, BR-ACC-02). 철회 불가. 상태 확인은 서비스가 먼저 하고, 여기서는 잘못된 호출만 막음
    public void requestWithdrawal(Instant now) {
        if (role != Role.CLIENT || status != MemberStatus.ACTIVE) {
            throw new IllegalStateException("탈퇴를 신청할 수 없는 회원 상태입니다: " + role + "/" + status);
        }
        this.status = MemberStatus.WITHDRAWAL_REQUESTED;
        this.withdrawalRequestedAt = now;
        this.updatedAt = now;
    }

    // 탈퇴 완료: 막는 조건이 모두 정리된 뒤에만 (호출자가 잠근 뒤 확인)
    public void completeWithdrawal(Instant now) {
        if (status != MemberStatus.WITHDRAWAL_REQUESTED) {
            throw new IllegalStateException("탈퇴를 완료할 수 없는 회원 상태입니다: " + status);
        }
        this.status = MemberStatus.WITHDRAWN;
        this.withdrawnAt = now;
        this.updatedAt = now;
    }

    public boolean isClient() {
        return role == Role.CLIENT;
    }

}
