package com.ragdesk.platform.account.auth;

import java.time.Clock;
import java.util.List;

import com.ragdesk.platform.account.repository.MemberAuthSessionRepository;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Component;

// 요청마다: 서명·만료가 검증된 액세스 토큰(JwtDecoder 통과) → 로그인 세션이 지금도 유효한지 DB 확인 → LoginUser
// 결과 모양은 DevLoginFilter와 같음 (principal = LoginUser) → 컨트롤러의 @AuthenticationPrincipal LoginUser 그대로 동작
// Converter 인터페이스를 구현하지 않는 이유: Converter 빈은 MVC 형변환기에도 자동 등록됨
@Component
public class AccessTokenAuthenticator {

    private final MemberAuthSessionRepository sessionRepository;
    private final Clock clock;

    public AccessTokenAuthenticator(MemberAuthSessionRepository sessionRepository, Clock clock) {
        this.sessionRepository = sessionRepository;
        this.clock = clock;
    }

    public UsernamePasswordAuthenticationToken authenticate(Jwt jwt) {
        // sub·sid·role 형식은 JwtDecoder의 검증기(AuthConfig)가 이미 확인함
        long memberId = Long.parseLong(jwt.getSubject());
        byte[] sessionId = RefreshTokenCodec.decodeSessionId(jwt.getClaimAsString(AuthConfig.CLAIM_SID));
        Role role = Role.valueOf(jwt.getClaimAsString(AuthConfig.CLAIM_ROLE));

        boolean current = sessionRepository.findById(memberId)
            .map(session -> session.isCurrent(sessionId, clock.instant()))
            .orElse(false);
        if (!current) {
            // 다른 곳에서 다시 로그인(sid 교체), 세션 만료, 폐기된 경우
            throw new InvalidBearerTokenException("로그인 세션이 유효하지 않습니다.");
        }

        LoginUser loginUser = new LoginUser(memberId, role);
        return UsernamePasswordAuthenticationToken.authenticated(
            loginUser, null, List.of(new SimpleGrantedAuthority(role.authority())));
    }

}
