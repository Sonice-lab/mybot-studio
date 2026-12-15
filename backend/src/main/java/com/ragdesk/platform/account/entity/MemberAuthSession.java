package com.ragdesk.platform.account.entity;

import java.security.MessageDigest;
import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

// member_auth_sessions (V2__p0_schema.sql, docs/erd.md 부록 JWT 인증 데이터 계약) — #10
// 회원당 현재 인증 1행 (PK = member_id). 새 로그인은 행을 새로 만들지 않고 값을 교체
// 토큰 원문은 저장하지 않음: session_id(16바이트)와 Refresh Token의 SHA-256 해시만
@Entity
@Table(name = "member_auth_sessions")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberAuthSession implements Persistable<Long> {

    @Id
    @Column(name = "member_id")
    private Long memberId;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "session_id", nullable = false, unique = true, length = 16)
    private byte[] sessionId;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "refresh_token_hash", nullable = false, unique = true, length = 32)
    private byte[] refreshTokenHash;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    // DB 컬럼이 아님. 막 만든 객체인지 표시 → save()가 SELECT 없이 바로 INSERT
    @Transient
    private boolean newEntity;

    // 처음 로그인한 회원: 새 행
    public static MemberAuthSession start(Long memberId, byte[] sessionId, byte[] refreshTokenHash,
                                          Instant now, Instant absoluteExpiry) {
        MemberAuthSession session = new MemberAuthSession();
        session.memberId = memberId;
        session.replace(sessionId, refreshTokenHash, now, absoluteExpiry);
        session.newEntity = true;
        return session;
    }

    // 다시 로그인: 같은 행의 식별자·해시·기간을 교체하고 폐기 기록을 지움 (ERD 부록)
    // sid가 바뀌므로 이전 로그인의 Access Token은 다음 요청부터 거절됨
    public void restart(byte[] sessionId, byte[] refreshTokenHash, Instant now, Instant absoluteExpiry) {
        replace(sessionId, refreshTokenHash, now, absoluteExpiry);
    }

    private void replace(byte[] sessionId, byte[] refreshTokenHash, Instant now, Instant absoluteExpiry) {
        this.sessionId = sessionId.clone();
        this.refreshTokenHash = refreshTokenHash.clone();
        this.createdAt = now;
        this.expiresAt = absoluteExpiry;
        this.revokedAt = null;
    }

    public boolean isActive(Instant now) {
        return revokedAt == null && now.isBefore(expiresAt);
    }

    public boolean isCurrent(byte[] tokenSessionId, Instant now) {
        return isActive(now) && MessageDigest.isEqual(sessionId, tokenSessionId);
    }

    // #66: 쿠키로 받은 refresh 토큰이 지금 저장된 것과 같은지 (비교 시간으로 값을 추측하지 못하게 MessageDigest.isEqual)
    public boolean hasRefreshTokenHash(byte[] tokenHash) {
        return MessageDigest.isEqual(refreshTokenHash, tokenHash);
    }

    // #66 회전: 해시만 교체. sid·기간은 그대로 → 다른 탭의 Access Token은 계속 유효, 7일 절대 만료도 늘리지 않음
    public void rotate(byte[] newRefreshTokenHash) {
        this.refreshTokenHash = newRefreshTokenHash.clone();
    }

    // #66 로그아웃: 폐기 시각 기록 → isActive()가 false (다시 로그인하면 restart()가 지움)
    public void revoke(Instant now) {
        this.revokedAt = now;
    }

    // 배열은 밖에서 바꿀 수 없도록 복사해서 반환
    public byte[] getSessionId() {
        return sessionId.clone();
    }

    @Override
    public Long getId() {
        return memberId;
    }

    @Override
    public boolean isNew() {
        return newEntity;
    }

    // 저장되거나 DB에서 읽어 온 뒤에는 새 것이 아님
    @PostPersist
    @PostLoad
    void markNotNew() {
        this.newEntity = false;
    }

}
