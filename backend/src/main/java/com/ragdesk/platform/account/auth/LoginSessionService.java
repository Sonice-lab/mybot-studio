package com.ragdesk.platform.account.auth;

import java.time.Clock;
import java.time.Instant;

import com.ragdesk.platform.account.entity.MemberAuthSession;
import com.ragdesk.platform.account.repository.MemberAuthSessionRepository;
import com.ragdesk.platform.account.repository.MemberRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 로그인 성공 → 회원당 세션 1개를 새로 시작하거나 교체 (다른 기기의 이전 세션은 즉시 무효)
// 회원 행을 먼저 잠그는 이유: 첫 로그인 동시 요청 시 세션 insert PK 충돌 방지 (ERD 문서 6번)
// 액세스 토큰은 여기서 발급하지 않음: 리디렉션 URL로 넘기면 기록·로그·Referer로 노출
//   → 프론트가 /auth/refresh로 받아 감
@Service
public class LoginSessionService {

    private final MemberRepository memberRepository;
    private final MemberAuthSessionRepository sessionRepository;
    private final AuthProperties properties;
    private final Clock clock;

    public LoginSessionService(MemberRepository memberRepository, MemberAuthSessionRepository sessionRepository,
                               AuthProperties properties, Clock clock) {
        this.memberRepository = memberRepository;
        this.sessionRepository = sessionRepository;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public LoginSession start(long memberId) {
        memberRepository.findByIdForUpdate(memberId)
            .orElseThrow(() -> new IllegalStateException("로그인할 회원이 없습니다: " + memberId));

        Instant now = clock.instant();
        Instant absoluteExpiry = TokenLifetime.absoluteExpiry(now, properties.refreshAbsoluteTtl());
        byte[] sessionId = RefreshTokenCodec.newSessionId();
        String refreshToken = RefreshTokenCodec.newToken();
        byte[] refreshTokenHash = RefreshTokenCodec.hash(refreshToken);

        sessionRepository.findById(memberId).ifPresentOrElse(
            // 변경 감지로 UPDATE (save 호출 불필요)
            session -> session.restart(sessionId, refreshTokenHash, now, absoluteExpiry),
            () -> sessionRepository.save(
                MemberAuthSession.start(memberId, sessionId, refreshTokenHash, now, absoluteExpiry)));

        return new LoginSession(refreshToken, absoluteExpiry);
    }

}
