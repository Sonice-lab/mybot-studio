package com.ragdesk.platform.chatbot.widget;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ragdesk.platform.chatbot.dto.WidgetBotView;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.chatbot.widget.WidgetTokenService.IssuedWidgetToken;
import com.ragdesk.platform.chatbot.widget.WidgetTokenVerifier.WidgetSession;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.error.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

class WidgetTokenServiceTest {

    private static final String SECRET = "test-only-widget-secret-at-least-32-bytes";
    private static final Instant NOW = Instant.parse("2026-12-09T03:00:00Z");
    private static final long BOT_ID = 7L;
    private static final String PUBLIC_ID = "pub-7";
    private static final String ORIGIN = "https://shop.example:443";

    private final MovableClock clock = new MovableClock(NOW);
    private final ChatbotService chatbotService = mock(ChatbotService.class);
    private WidgetTokenService service;

    @BeforeEach
    void setUp() {
        service = new WidgetTokenService(new WidgetProperties(SECRET, Duration.ofMinutes(10)), chatbotService, clock);
        givenAllowedOrigins(ORIGIN);
    }

    @Test
    void issuedTokenVerifiesToSameBot() {
        IssuedWidgetToken issued = service.issue(BOT_ID, PUBLIC_ID, ORIGIN);

        WidgetSession session = service.verify(PUBLIC_ID, bearer(issued));

        assertThat(issued.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(10)));
        assertThat(session.botId()).isEqualTo(BOT_ID);
        assertThat(session.tokenId()).isNotBlank();
    }

    @Test
    void eachIssueHasDifferentTokenId() {
        String first = service.verify(PUBLIC_ID, bearer(service.issue(BOT_ID, PUBLIC_ID, ORIGIN))).tokenId();
        String second = service.verify(PUBLIC_ID, bearer(service.issue(BOT_ID, PUBLIC_ID, ORIGIN))).tokenId();

        assertThat(first).isNotEqualTo(second); // 빈도 제한이 토큰마다 따로 셈
    }

    @Test
    void missingOrMalformedHeaderIsUnauthenticated() {
        expectError(null, CommonErrorCode.UNAUTHENTICATED);
        expectError("", CommonErrorCode.UNAUTHENTICATED);
        expectError("Basic abc", CommonErrorCode.UNAUTHENTICATED);
        expectError("Bearer not-a-jwt", CommonErrorCode.UNAUTHENTICATED);
    }

    @Test
    void tamperedTokenIsUnauthenticated() {
        String token = service.issue(BOT_ID, PUBLIC_ID, ORIGIN).token();
        String[] parts = token.split("\\.");
        String forged = parts[0] + "." + parts[1] + "." + (parts[2].charAt(0) == 'A' ? 'B' : 'A') + parts[2].substring(1);

        expectError("Bearer " + forged, CommonErrorCode.UNAUTHENTICATED);
    }

    @Test
    void managementJwtKeyCannotSignWidgetToken() {
        // 관리 API JWT 서명 키(JWT_SECRET 원본)로 만든 토큰은 위젯에서 통하면 안 됨 (상호 대체 금지)
        SecretKeySpec managementKey = new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        JwtClaimsSet claims = JwtClaimsSet.builder()
            .issuer(WidgetTokenService.ISSUER).subject(PUBLIC_ID).id("forged")
            .issuedAt(NOW).expiresAt(NOW.plusSeconds(600))
            .claim(WidgetTokenService.CLAIM_BOT_ID, BOT_ID).claim(WidgetTokenService.CLAIM_ORIGIN, ORIGIN)
            .build();
        String token = NimbusJwtEncoder.withSecretKey(managementKey).build()
            .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();

        expectError("Bearer " + token, CommonErrorCode.UNAUTHENTICATED);
    }

    @Test
    void tokenForOtherBotIsUnauthenticated() {
        IssuedWidgetToken issued = service.issue(BOT_ID, PUBLIC_ID, ORIGIN);

        assertThatThrownBy(() -> service.verify("pub-other", bearer(issued)))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.UNAUTHENTICATED));
    }

    @Test
    void expiresExactlyAtExpiry() {
        IssuedWidgetToken issued = service.issue(BOT_ID, PUBLIC_ID, ORIGIN);

        clock.set(issued.expiresAt().minusSeconds(1));
        assertThat(service.verify(PUBLIC_ID, bearer(issued)).botId()).isEqualTo(BOT_ID);

        clock.set(issued.expiresAt());
        expectError(bearer(issued), WidgetErrorCode.WIDGET_TOKEN_EXPIRED);
    }

    @Test
    void originRemovedAfterIssueIsRejected() {
        IssuedWidgetToken issued = service.issue(BOT_ID, PUBLIC_ID, ORIGIN);

        givenAllowedOrigins("https://other.example:443"); // 발급 뒤 고객이 도메인을 삭제

        expectError(bearer(issued), WidgetErrorCode.ORIGIN_NOT_ALLOWED);
    }

    @Test
    void tokenToStringHidesToken() {
        IssuedWidgetToken issued = service.issue(BOT_ID, PUBLIC_ID, ORIGIN);

        assertThat(issued.toString()).doesNotContain(issued.token());
    }

    private void givenAllowedOrigins(String... origins) {
        when(chatbotService.findWidgetBot(PUBLIC_ID))
            .thenReturn(new WidgetBotView(BOT_ID, true, List.of(origins), null));
    }

    private void expectError(String header, ErrorCode code) {
        assertThatThrownBy(() -> service.verify(PUBLIC_ID, header))
            .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(code));
    }

    private static String bearer(IssuedWidgetToken issued) {
        return "Bearer " + issued.token();
    }

    // 테스트 중 시간을 앞으로 옮길 수 있는 시계
    private static final class MovableClock extends Clock {
        private Instant now;

        MovableClock(Instant now) {
            this.now = now;
        }

        void set(Instant now) {
            this.now = now;
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
