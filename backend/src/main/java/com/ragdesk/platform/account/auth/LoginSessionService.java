package com.ragdesk.platform.account.auth;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import com.ragdesk.platform.account.entity.MemberAuthSession;
import com.ragdesk.platform.account.repository.MemberAuthSessionRepository;
import com.ragdesk.platform.account.repository.MemberRepository;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// 로그인 성공 → 회원당 세션 1개를 새로 시작하거나 교체 (다른 기기의 이전 세션은 즉시 무효)
// 로그아웃(#66) → 현재 세션 폐기
// 회원 행을 먼저 잠그는 이유: 첫 로그인 동시 요청 시 세션 insert PK 충돌 방지, 갱신·로그아웃과 한 줄 (ERD 부록)
// 이전 세션이 무효가 되면 LoginSessionInvalidatedEvent 발행 → #143이 그 sid의 STOMP 연결을 닫음
// 액세스 토큰은 여기서 발급하지 않음: 리디렉션 URL로 넘기면 기록·로그·Referer로 노출
//   → 프론트가 /auth/refresh로 받아 감
@Service
public class LoginSessionService {

    private final MemberRepository memberRepository;
    private final MemberAuthSessionRepository sessionRepository;
    private final AuthProperties properties;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;

    public LoginSessionService(MemberRepository memberRepository, MemberAuthSessionRepository sessionRepository,
                               AuthProperties properties, Clock clock, ApplicationEventPublisher eventPublisher) {
        this.memberRepository = memberRepository;
        this.sessionRepository = sessionRepository;
        this.properties = properties;
        this.clock = clock;
        this.eventPublisher = eventPublisher;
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
            session -> {
                // 교체 전에 이전 sid를 꺼내 둠. 이미 로그아웃한 세션은 연결도 정리됐으므로 알리지 않음
                byte[] previousSessionId = session.getSessionId();
                boolean wasNotRevoked = session.getRevokedAt() == null;
                // 변경 감지로 UPDATE (save 호출 불필요)
                session.restart(sessionId, refreshTokenHash, now, absoluteExpiry);
                if (wasNotRevoked) {
                    eventPublisher.publishEvent(LoginSessionInvalidatedEvent.of(memberId, previousSessionId));
                }
            },
            () -> sessionRepository.save(
                MemberAuthSession.start(memberId, sessionId, refreshTokenHash, now, absoluteExpiry)));

        return new LoginSession(refreshToken, absoluteExpiry);
    }

    // API-02-06 로그아웃 (#66): 쿠키의 refresh 토큰이 지금 세션 것일 때만 폐기 (ERD 부록: 현재 인증과 일치하는 행에만)
    // → 같은 sid의 Access Token도 다음 요청부터 401
    // 이미 회전된 옛 토큰·없는 토큰·이미 폐기된 세션이면 아무것도 안 함 (쿠키 삭제는 컨트롤러가 항상 함)
    @Transactional
    public void logout(String refreshToken) {
        byte[] presentedHash = RefreshTokenCodec.hash(refreshToken);

        // 갱신과 같은 순서: ID만 조회 → 회원 행 잠금 → 세션 잠금 읽기 (TokenRefreshService 주석 참고)
        Optional<Long> memberId = sessionRepository.findMemberIdByRefreshTokenHash(presentedHash);
        if (memberId.isEmpty()) {
            return;
        }
        memberRepository.findByIdForUpdate(memberId.get());

        Instant now = clock.instant();
        sessionRepository.findByMemberIdForUpdate(memberId.get())
            .filter(session -> session.getRevokedAt() == null && session.hasRefreshTokenHash(presentedHash))
            .ifPresent(session -> {
                session.revoke(now);
                eventPublisher.publishEvent(LoginSessionInvalidatedEvent.of(memberId.get(), session.getSessionId()));
            });
    }

    // #70 탈퇴 완료: 회원의 현재 세션 폐기 → 같은 sid의 Access Token·Refresh Token 모두 다음 요청부터 401
    // 호출자 트랜잭션 안에서만, 호출자가 회원 행을 먼저 잠근 뒤 (ERD 부록: 회원 → 세션)
    // 이미 폐기됐거나 세션이 없으면 아무것도 안 함
    @Transactional(propagation = Propagation.MANDATORY)
    public void revokeCurrent(long memberId) {
        Instant now = clock.instant();
        sessionRepository.findByMemberIdForUpdate(memberId)
            .filter(session -> session.getRevokedAt() == null)
            .ifPresent(session -> {
                session.revoke(now);
                eventPublisher.publishEvent(LoginSessionInvalidatedEvent.of(memberId, session.getSessionId()));
            });
    }
}
