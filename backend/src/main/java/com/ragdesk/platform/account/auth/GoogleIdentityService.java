package com.ragdesk.platform.account.auth;

import java.time.Clock;

import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.MemberStatus;
import com.ragdesk.platform.account.repository.MemberRepository;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

// 구글 사용자 → 우리 회원 ID
// 있음: 그 회원 (운영자는 팀장이 issuer·subject로 미리 등록) / 없음: CLIENT + PROFILE_REQUIRED로 생성
// 일부러 @Transactional 없음: 첫 로그인 동시 요청의 UK 충돌을 잡고 다시 조회하려면
//   save와 재조회가 각자 짧은 트랜잭션이어야 함 (하나로 묶으면 충돌 순간 롤백 전용이 됨)
@Service
public class GoogleIdentityService {

    private final MemberRepository memberRepository;
    private final Clock clock;

    public GoogleIdentityService(MemberRepository memberRepository, Clock clock) {
        this.memberRepository = memberRepository;
        this.clock = clock;
    }

    public long resolveMemberId(GoogleIdentity identity) {
        if (!identity.emailVerified()) {
            throw new LoginRejectedException(LoginRejectedException.Reason.EMAIL_NOT_VERIFIED);
        }
        Member member = memberRepository.findByIssuerAndSubject(identity.issuer(), identity.subject())
            .orElseGet(() -> createClient(identity));

        // PROFILE_REQUIRED는 정보 입력을 위해 허용, 나머지는 canUseService 규칙 (#26)
        if (member.getStatus() != MemberStatus.PROFILE_REQUIRED && !member.getStatus().canUseService()) {
            throw new LoginRejectedException(LoginRejectedException.Reason.ACCOUNT_BLOCKED);
        }
        return member.getId();
    }

    private Member createClient(GoogleIdentity identity) {
        try {
            return memberRepository.save(
                Member.newClient(identity.issuer(), identity.subject(), identity.email(), clock.instant()));
        } catch (DataIntegrityViolationException alreadyCreated) {
            // 같은 계정의 동시 첫 로그인: 다른 요청이 먼저 만듦 → 그 회원을 사용
            return memberRepository.findByIssuerAndSubject(identity.issuer(), identity.subject())
                .orElseThrow(() -> alreadyCreated);
        }
    }

}
