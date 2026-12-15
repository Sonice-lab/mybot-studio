package com.ragdesk.platform.account.repository;

import java.util.Optional;

import com.ragdesk.platform.account.entity.MemberAuthSession;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

// account 모듈 전용 (#10). PK = member_id 이므로 findById(memberId)가 "이 회원의 현재 세션"
public interface MemberAuthSessionRepository extends JpaRepository<MemberAuthSession, Long> {

    // 해시로 세션 찾기 (UK uk_member_auth_sessions_refresh_token_hash). 테스트에서 저장 결과 확인용
    Optional<MemberAuthSession> findByRefreshTokenHash(byte[] refreshTokenHash);

    // #66: 잠금 전 조회는 회원 ID 숫자만 → 세션 엔티티를 영속성 컨텍스트에 올리지 않음
    @Query("select s.memberId from MemberAuthSession s where s.refreshTokenHash = :hash")
    Optional<Long> findMemberIdByRefreshTokenHash(@Param("hash") byte[] hash);

    // #66: 회원 행 잠금 뒤 세션도 잠금 읽기(FOR UPDATE) → MySQL 스냅샷이 아니라 막 커밋된 최신 값을 읽음
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from MemberAuthSession s where s.memberId = :memberId")
    Optional<MemberAuthSession> findByMemberIdForUpdate(@Param("memberId") Long memberId);

}
