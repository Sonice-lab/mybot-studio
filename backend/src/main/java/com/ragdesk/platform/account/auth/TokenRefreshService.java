package com.ragdesk.platform.account.auth;

import java.time.Clock;
import java.time.Instant;

import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.MemberAuthSession;
import com.ragdesk.platform.account.repository.MemberAuthSessionRepository;
import com.ragdesk.platform.account.repository.MemberRepository;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;


import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// API-02-10 단순 refresh (1차): refresh 토큰 해시로 세션 확인 → 같은 sid로 액세스 토큰 발급
// 회전(새 refresh 토큰 교체)은 P1 #66 → 그때 쓰기 트랜잭션으로 변경
// 실패는 이유와 상관없이 401 (계약: 누락·만료·폐기·불일치·차단 구분 없이 공통 401, 403은 CSRF 전용)
@Service
public class TokenRefreshService {

    private final MemberAuthSessionRepository sessionRepository;
    private final MemberRepository memberRepository;
    private final AccessTokenIssuer accessTokenIssuer;
    private final Clock clock;

    public TokenRefreshService(MemberAuthSessionRepository sessionRepository, MemberRepository memberRepository,
                               AccessTokenIssuer accessTokenIssuer, Clock clock) {
        this.sessionRepository = sessionRepository;
        this.memberRepository = memberRepository;
        this.accessTokenIssuer = accessTokenIssuer;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AccessTokenIssuer.IssuedAccessToken refresh(String refreshToken) {
        Instant now = clock.instant();
        MemberAuthSession session = sessionRepository.findByRefreshTokenHash(RefreshTokenCodec.hash(refreshToken))
            .filter(found -> found.isActive(now))
            .orElseThrow(TokenRefreshService::unauthenticated);

        // 역할·상태는 발급 시점의 DB 값 (로그인 후 차단되면 여기서 막힘)
        Member member = memberRepository.findById(session.getMemberId())
            .filter(found -> found.getStatus().canLogIn())
            .orElseThrow(TokenRefreshService::unauthenticated);

        try {
            return accessTokenIssuer.issue(member.getId(), member.getRole(), session.getSessionId(),
                session.getExpiresAt());
        } catch (IllegalStateException lessThanOneSecondLeft) {
            // TokenLifetime.accessWindow: 절대 만료까지 1초 미만이면 발급 불가 → 사실상 만료
            throw unauthenticated();
        }
    }

    private static BusinessException unauthenticated() {
        return new BusinessException(CommonErrorCode.UNAUTHENTICATED);
    }

}
