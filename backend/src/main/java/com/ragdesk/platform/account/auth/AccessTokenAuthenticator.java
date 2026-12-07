package com.ragdesk.platform.account.auth;

import java.time.Clock;
import java.util.List;

import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.repository.MemberAuthSessionRepository;
import com.ragdesk.platform.account.repository.MemberRepository;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

// 요청마다: 서명·만료가 검증된 액세스 토큰(JwtDecoder 통과) → 로그인 세션 유효 → 현재 계정 상태 → LoginUser
// 보안 정책 부록: "HTTP는 서명·만료와 현재 계정 및 인증 상태를 검증한다"
//   → 차단(DISABLED 등)된 회원은 토큰 만료(최대 30분)를 기다리지 않고 다음 요청부터 401
// 역할은 토큰이 아니라 DB 값 사용: 권한 변경이 다음 요청부터 반영 (토큰 role 클레임은 형식 검증만)
// 결과 모양은 DevLoginFilter와 같음 (principal = LoginUser) → 컨트롤러의 @AuthenticationPrincipal LoginUser 그대로 동작
// Converter 인터페이스를 구현하지 않는 이유: Converter 빈은 MVC 형변환기에도 자동 등록됨
@Component
public class AccessTokenAuthenticator {

    private final MemberAuthSessionRepository sessionRepository;
    private final MemberRepository memberRepository;
    private final Clock clock;

    public AccessTokenAuthenticator(MemberAuthSessionRepository sessionRepository, MemberRepository memberRepository,
                                    Clock clock) {
        this.sessionRepository = sessionRepository;
        this.memberRepository = memberRepository;
        this.clock = clock;
    }

    // 읽기 전용 트랜잭션: 세션·회원 조회 2번이 DB 연결 하나를 함께 사용
    @Transactional(readOnly = true)
    public UsernamePasswordAuthenticationToken authenticate(Jwt jwt) {
        // sub·sid 형식은 JwtDecoder의 검증기(AuthConfig)가 이미 확인함
        long memberId = Long.parseLong(jwt.getSubject());
        byte[] sessionId = RefreshTokenCodec.decodeSessionId(jwt.getClaimAsString(AuthConfig.CLAIM_SID));

        boolean current = sessionRepository.findById(memberId)
            .map(session -> session.isCurrent(sessionId, clock.instant()))
            .orElse(false);
        if (!current) {
            // 다른 곳에서 다시 로그인(sid 교체), 세션 만료, 폐기된 경우
            throw new InvalidBearerTokenException("로그인 세션이 유효하지 않습니다.");
        }

        Member member = memberRepository.findById(memberId)
            .filter(found -> found.getStatus().canLogIn())
            .orElseThrow(() -> new InvalidBearerTokenException("이용할 수 없는 계정입니다."));

        Role role = member.getRole();
        LoginUser loginUser = new LoginUser(memberId, role);
        return UsernamePasswordAuthenticationToken.authenticated(
            loginUser, null, List.of(new SimpleGrantedAuthority(role.authority())));
    }

}
