package com.ragdesk.platform.account.repository;

import java.util.Optional;

import com.ragdesk.platform.account.entity.Member;
import org.springframework.data.jpa.repository.JpaRepository;

// account 모듈 전용. 다른 모듈은 이 repository를 쓰지 말고 AccountService 계약을 사용 (컨벤션 4장)
public interface MemberRepository extends JpaRepository<Member, Long> {

    // 구글 로그인 콜백에서 사용 (#10). issuer+subject 정확히 일치만 (UK uk_members_issuer_subject)
    Optional<Member> findByIssuerAndSubject(String issuer, String subject);

}
