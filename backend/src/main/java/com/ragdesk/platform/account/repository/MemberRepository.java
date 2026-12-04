package com.ragdesk.platform.account.repository;

import java.util.List;
import java.util.Optional;

import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.MemberStatus;
import com.ragdesk.platform.global.auth.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

// account 모듈 전용. 다른 모듈은 이 repository를 쓰지 말고 AccountService 계약을 사용 (컨벤션 4장)
public interface MemberRepository extends JpaRepository<Member, Long> {

    // 구글 로그인 콜백에서 사용 (#10). issuer+subject 정확히 일치만 (UK uk_members_issuer_subject)
    Optional<Member> findByIssuerAndSubject(String issuer, String subject);

    // 엔티티 전체가 아니라 id 컬럼만 읽음. 인덱스 ix_members_role_status(role, status)를 탐
    @Query("select m.id from Member m where m.role = :role and m.status = :status order by m.id")
    List<Long> findIdsByRoleAndStatus(@Param("role") Role role, @Param("status") MemberStatus status);
}
