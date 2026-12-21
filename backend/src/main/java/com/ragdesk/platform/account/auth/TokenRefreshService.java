package com.ragdesk.platform.account.auth;

import java.time.Clock;
import java.time.Instant;

import com.ragdesk.platform.account.auth.AccessTokenIssuer.IssuedAccessToken;
import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.MemberAuthSession;
import com.ragdesk.platform.account.repository.MemberAuthSessionRepository;
import com.ragdesk.platform.account.repository.MemberRepository;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// API-02-10 refresh + 회전 (#66, 상세설계 부록 "JWT 발급·회전")
// 순서: 해시로 회원 ID만 조회 → 회원 행 잠금 → 세션 잠금 읽기 → 해시·만료 재확인 → Access 발급 → 해시 교체 → 커밋
// - 같은 토큰 동시 사용: 회원 행 잠금으로 한 줄. 뒤 요청은 바뀐 해시를 보고 401, 앞 요청의 세션은 건드리지 않음
// - 새 refresh 쿠키는 커밋 후 컨트롤러가 Set-Cookie로 보냄
// 실패는 이유와 상관없이 401 (계약: 누락·만료·폐기·불일치·차단 구분 없이 공통 401, 403은 CSRF 전용)
// 거절 이유는 로그에만 남김: UNKNOWN_TOKEN·MEMBER_BLOCKED·SESSION_INACTIVE·HASH_CHANGED·NEAR_EXPIRY (컨트롤러: NO_COOKIE·BAD_FORMAT)
@Service
public class TokenRefreshService {

    private static final Logger log = LoggerFactory.getLogger(TokenRefreshService.class);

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

    @Transactional
    public RefreshResult refresh(String refreshToken) {
        byte[] presentedHash = RefreshTokenCodec.hash(refreshToken);

        // ① 숫자만 조회: 세션 엔티티는 아직 올리지 않음
        //    없음 = 현재 해시가 아닌 토큰 (이미 회전된 옛 토큰이거나 모르는 토큰)
        long memberId = sessionRepository.findMemberIdByRefreshTokenHash(presentedHash)
            .orElseThrow(() -> rejected("UNKNOWN_TOKEN", null));

        // ② 회원 행 잠금 (로그인·로그아웃과 같은 자물쇠). 역할·상태도 여기서 최신 값
        Member member = memberRepository.findByIdForUpdate(memberId)
            .filter(found -> found.getStatus().canLogIn())
            .orElseThrow(() -> rejected("MEMBER_BLOCKED", memberId));

        // ③ 잠금 읽기로 최신 세션 → 만료·폐기면 SESSION_INACTIVE, 그사이 다른 요청이 회전했으면 HASH_CHANGED
        Instant now = clock.instant();
        MemberAuthSession session = sessionRepository.findByMemberIdForUpdate(memberId)
            .filter(found -> found.isActive(now))
            .orElseThrow(() -> rejected("SESSION_INACTIVE", memberId));
        if (!session.hasRefreshTokenHash(presentedHash)) {
            throw rejected("HASH_CHANGED", memberId);
        }

        // ④ Access를 먼저 발급: 절대 만료까지 1초 미만이면 여기서 401 → 해시는 바꾸지 않음
        IssuedAccessToken accessToken;
        try {
            accessToken = accessTokenIssuer.issue(memberId, member.getRole(), session.getSessionId(),
                session.getExpiresAt());
        } catch (IllegalStateException lessThanOneSecondLeft) {
            throw rejected("NEAR_EXPIRY", memberId);
        }

        // ⑤ 회전: 해시만 교체 (변경 감지로 커밋 때 UPDATE). sid·절대 만료는 그대로
        String newRefreshToken = RefreshTokenCodec.newToken();
        session.rotate(RefreshTokenCodec.hash(newRefreshToken));
        return new RefreshResult(accessToken, new LoginSession(newRefreshToken, session.getExpiresAt()));
    }

    // 거절 이유를 로그로 남기고 공통 401 (#66 후속, 통합테스트 1차 버그 6 원인 확인용)
    // 토큰·해시·세션 ID는 남기지 않음. 회원 ID는 내부 번호라 남김 (UNKNOWN_TOKEN은 회원을 알 수 없어 없음)
    private static BusinessException rejected(String reason, Long memberId) {
        log.info("refresh rejected: reason={} memberId={}", reason, memberId);
        return new BusinessException(CommonErrorCode.UNAUTHENTICATED);
    }

}
