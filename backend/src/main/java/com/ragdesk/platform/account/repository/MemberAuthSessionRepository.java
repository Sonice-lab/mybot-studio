package com.ragdesk.platform.account.repository;

import java.util.Optional;

import com.ragdesk.platform.account.entity.MemberAuthSession;
import org.springframework.data.jpa.repository.JpaRepository;

// account 모듈 전용 (#10). PK = member_id 이므로 findById(memberId)가 "이 회원의 현재 세션"
public interface MemberAuthSessionRepository extends JpaRepository<MemberAuthSession, Long> {

    // /auth/refresh: 쿠키의 Refresh Token 해시로 세션 찾기 (UK uk_member_auth_sessions_refresh_token_hash)
    Optional<MemberAuthSession> findByRefreshTokenHash(byte[] refreshTokenHash);

}
