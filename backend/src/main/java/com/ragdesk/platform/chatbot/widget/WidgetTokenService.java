package com.ragdesk.platform.chatbot.widget;

import com.ragdesk.platform.chatbot.dto.WidgetBotView;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

// 위젯 토큰 발급·검증 (#30, security-policy 74행)
// 토큰 = HS256 JWT. 클레임 iss·sub(공개 ID)·bid(챗봇 ID)·org(부모 사이트 origin)·jti(토큰 ID)·iat·exp
// 관리 API JWT와 서로 대신 쓸 수 없게 서명 키를 분리함 (같은 JWT_SECRET에서 용도별로 파생)
@Service
@EnableConfigurationProperties(WidgetProperties.class)
public class WidgetTokenService implements WidgetTokenVerifier {

    static final String ISSUER = "ragdesk-widget";
    static final String KEY_PURPOSE = "widget";
    static final String CLAIM_BOT_ID = "bid";
    static final String CLAIM_ORIGIN = "org";
    private static final String BEARER = "Bearer ";
    private static final String HMAC = "HmacSHA256";

    private static final OAuth2Error INVALID_CLAIMS =
        new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "위젯 토큰 클레임이 올바르지 않습니다", null);

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final ChatbotService chatbotService;
    private final WidgetProperties properties;
    private final Clock clock;

    public WidgetTokenService(WidgetProperties properties, ChatbotService chatbotService, Clock clock) {
        // 인코더·디코더를 빈으로 등록하지 않음: 같은 타입의 관리 JWT 빈과 섞여 엉뚱한 곳에 주입되는 것을 막음
        SecretKey key = deriveKey(properties.tokenSecret(), KEY_PURPOSE);
        this.encoder = NimbusJwtEncoder.withSecretKey(key).build();
        NimbusJwtDecoder nimbus = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        // 기본 검사기(만료 60초 허용)를 교체: 만료는 아래 verify에서 직접 봐서 EXPIRED와 위조를 구분
        nimbus.setJwtValidator(claimsValidator());
        this.decoder = nimbus;
        this.chatbotService = chatbotService;
        this.properties = properties;
        this.clock = clock;
    }

    // 세션 발급 API(API-06-13)에서 사용. 허용 도메인·운영 상태 확인은 부르는 쪽이 먼저 끝낼 것
    // origin: OriginNormalizer로 정규화한 값 (허용 목록과 글자 그대로 비교하므로)
    public IssuedWidgetToken issue(long botId, String publicId, String origin) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.tokenTtl());
        JwtClaimsSet claims = JwtClaimsSet.builder()
            .issuer(ISSUER)
            .subject(publicId)
            .id(UUID.randomUUID().toString())
            .issuedAt(now)
            .expiresAt(expiresAt)
            .claim(CLAIM_BOT_ID, botId)
            .claim(CLAIM_ORIGIN, origin)
            .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedWidgetToken(token, expiresAt);
    }

    @Override
    public WidgetSession verify(String publicId, String authorizationHeader) {
        Jwt jwt = decode(authorizationHeader);

        // 서명이 맞은 뒤에야 만료를 봄 → 위조 토큰에는 "만료"라는 정보도 주지 않음
        if (!clock.instant().isBefore(jwt.getExpiresAt())) {
            throw new BusinessException(WidgetErrorCode.WIDGET_TOKEN_EXPIRED);
        }
        // 다른 챗봇용 토큰을 이 주소에 쓰는 것 차단
        if (!publicId.equals(jwt.getSubject())) {
            throw unauthenticated();
        }

        // 요청마다 현재 정책 확인: 발급 뒤에 허용 도메인이 삭제됐으면 남은 10분도 쓰지 못하게 (security-policy 74행)
        WidgetBotView bot = chatbotService.findWidgetBot(publicId);
        long botId = ((Number) jwt.getClaim(CLAIM_BOT_ID)).longValue();
        if (bot.botId() == null || bot.botId() != botId) {
            throw unauthenticated();
        }
        if (!bot.allowedOrigins().contains(jwt.getClaimAsString(CLAIM_ORIGIN))) {
            throw new BusinessException(WidgetErrorCode.ORIGIN_NOT_ALLOWED);
        }
        return new WidgetSession(botId, jwt.getId());
    }

    private Jwt decode(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith(BEARER)) {
            throw unauthenticated();
        }
        try {
            return decoder.decode(authorizationHeader.substring(BEARER.length()));
        } catch (JwtException e) {
            throw unauthenticated(); // 위조·형식 오류·클레임 누락. 원인은 응답에 드러내지 않음
        }
    }

    // 서명이 맞은 토큰에 대해 추가로 확인: 발급자, 필수 클레임
    private static OAuth2TokenValidator<Jwt> claimsValidator() {
        OAuth2TokenValidator<Jwt> requiredClaims = jwt -> {
            boolean valid = jwt.getExpiresAt() != null   // exp가 없으면 영원히 유효해지므로 필수
                && jwt.getSubject() != null
                && jwt.getId() != null
                && jwt.getClaim(CLAIM_BOT_ID) instanceof Number
                && jwt.getClaimAsString(CLAIM_ORIGIN) != null;
            return valid ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(INVALID_CLAIMS);
        };
        return new DelegatingOAuth2TokenValidator<>(new JwtIssuerValidator(ISSUER), requiredClaims);
    }

    // 하나의 비밀값에서 용도별 키를 만듦: HMAC(비밀값, 용도 이름)
    static SecretKey deriveKey(String secret, String purpose) {
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC));
            return new SecretKeySpec(mac.doFinal(purpose.getBytes(StandardCharsets.UTF_8)), HMAC);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256을 사용할 수 없습니다", e);
        }
    }

    private static BusinessException unauthenticated() {
        return new BusinessException(CommonErrorCode.UNAUTHENTICATED);
    }

    // API-06-13 응답의 token·expiresAt
    public record IssuedWidgetToken(String token, Instant expiresAt) {

        @Override
        public String toString() {
            return "IssuedWidgetToken[token=***, expiresAt=" + expiresAt + "]";
        }
    }
}
