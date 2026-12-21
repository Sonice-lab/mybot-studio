package com.ragdesk.platform.account.repository;

import java.util.List;
import java.util.Optional;

import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.MemberStatus;
import com.ragdesk.platform.global.auth.Role;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

// account 모듈 전용. 다른 모듈은 이 repository를 쓰지 말고 AccountService 계약을 사용 (컨벤션 4장)
public interface MemberRepository extends JpaRepository<Member, Long> {

    // 구글 로그인 콜백에서 사용 (#10). issuer+subject 정확히 일치만 (UK uk_members_issuer_subject)
    Optional<Member> findByIssuerAndSubject(String issuer, String subject);

    // 엔티티 전체가 아니라 id 컬럼만 읽음. 인덱스 ix_members_role_status(role, status)를 탐
    @Query("select m.id from Member m where m.role = :role and m.status = :status order by m.id")
    List<Long> findIdsByRoleAndStatus(@Param("role") Role role, @Param("status") MemberStatus status);

    // SELECT ... FOR UPDATE: 필수정보 저장·새 로그인처럼 같은 회원의 동시 요청을 한 줄로 세울 때 (ERD: 회원 행을 먼저 잠금)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Member m where m.id = :id")
    Optional<Member> findByIdForUpdate(@Param("id") Long id);

    // SELECT ... FOR SHARE: 신규 업무 진입 확인 (#70). 탈퇴 신청(FOR UPDATE)과는 한 줄로 서고, 신규 업무끼리는 서로 막지 않음
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select m from Member m where m.id = :id")
    Optional<Member> findByIdForShare(@Param("id") Long id);
}
