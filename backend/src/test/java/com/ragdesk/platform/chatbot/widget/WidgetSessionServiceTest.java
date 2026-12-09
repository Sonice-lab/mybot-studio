package com.ragdesk.platform.chatbot.widget;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ragdesk.platform.chatbot.dto.PublicSettings;
import com.ragdesk.platform.chatbot.dto.WidgetBotView;
import com.ragdesk.platform.chatbot.dto.WidgetSessionView;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.chatbot.service.OriginNormalizer;
import com.ragdesk.platform.chatbot.widget.WidgetTokenService.IssuedWidgetToken;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.error.ErrorCode;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WidgetSessionServiceTest {

    private static final String PUBLIC_ID = "pub-7";
    private static final long BOT_ID = 7L;
    private static final String IP = "203.0.113.1";
    private static final String ALLOWED = "https://shop.example:443";
    private static final PublicSettings SETTINGS =
        new PublicSettings("상담봇", "예시상점", "안녕하세요", "#3366FF", null, null);

    private final InMemoryWidgetRateLimiter rateLimiter = mock(InMemoryWidgetRateLimiter.class);
    private final ChatbotService chatbotService = mock(ChatbotService.class);
    private final WidgetTokenService tokenService = mock(WidgetTokenService.class);
    private final WidgetSessionService service =
        new WidgetSessionService(rateLimiter, chatbotService, new OriginNormalizer(), tokenService);

    @BeforeEach
    void setUp() {
        givenBot(true, ALLOWED);
    }

    @Test
    void issuesTokenForAllowedOriginWithNormalizedValue() {
        Instant expiresAt = Instant.parse("2026-12-09T03:10:00Z");
        when(tokenService.issue(BOT_ID, PUBLIC_ID, ALLOWED)).thenReturn(new IssuedWidgetToken("t", expiresAt));

        // 기본 포트·대문자가 섞여 와도 정규화해서 비교·발급
        WidgetSessionView view = service.issue(PUBLIC_ID, "https://SHOP.example", IP);

        assertThat(view.token()).isEqualTo("t");
        assertThat(view.expiresAt()).isEqualTo(expiresAt);
        assertThat(view.publicSettings()).isEqualTo(SETTINGS);
    }

    @Test
    void rateLimitedBeforeLookingUpBot() {
        doThrow(new BusinessException(CommonErrorCode.RATE_LIMITED)).when(rateLimiter).checkSessionIssue(IP);

        expectError("https://shop.example", CommonErrorCode.RATE_LIMITED);
        verifyNoInteractions(chatbotService, tokenService);
    }

    @Test
    void malformedOriginIsNotAllowed() {
        expectError("not a url", WidgetErrorCode.ORIGIN_NOT_ALLOWED);
        expectError("https://*.shop.example", WidgetErrorCode.ORIGIN_NOT_ALLOWED);
        verifyNoInteractions(tokenService);
    }

    @Test
    void originOutsideAllowListIsNotAllowed() {
        expectError("https://evil.example", WidgetErrorCode.ORIGIN_NOT_ALLOWED);
        expectError("http://shop.example", WidgetErrorCode.ORIGIN_NOT_ALLOWED); // scheme이 다르면 다른 사이트
        verifyNoInteractions(tokenService);
    }

    @Test
    void unavailableBotIsRejectedOnlyAfterOriginCheck() {
        givenBot(false, ALLOWED);

        expectError("https://shop.example", WidgetErrorCode.BOT_UNAVAILABLE);
        // 허용되지 않은 사이트는 꺼짐 여부 대신 403
        expectError("https://evil.example", WidgetErrorCode.ORIGIN_NOT_ALLOWED);
        verify(tokenService, never()).issue(anyLong(), anyString(), anyString());
    }

    @Test
    void unknownPublicIdIsNotFound() {
        when(chatbotService.findWidgetBot("pub-none"))
            .thenThrow(new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        assertThatThrownBy(() -> service.issue("pub-none", "https://shop.example", IP))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    private void givenBot(boolean available, String... origins) {
        when(chatbotService.findWidgetBot(PUBLIC_ID))
            .thenReturn(new WidgetBotView(BOT_ID, available, List.of(origins), SETTINGS));
    }

    private void expectError(String parentOrigin, ErrorCode code) {
        assertThatThrownBy(() -> service.issue(PUBLIC_ID, parentOrigin, IP))
            .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(code));
    }
}
