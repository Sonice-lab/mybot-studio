package com.ragdesk.platform.chatbot.widget;

import com.ragdesk.platform.chatbot.ChatbotErrorCode;
import com.ragdesk.platform.chatbot.dto.WidgetBotView;
import com.ragdesk.platform.chatbot.dto.WidgetSessionView;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.chatbot.service.OriginNormalizer;
import com.ragdesk.platform.chatbot.widget.WidgetTokenService.IssuedWidgetToken;
import com.ragdesk.platform.global.error.BusinessException;
import org.springframework.stereotype.Service;

// 위젯 세션 발급 (API-06-13, #30)
// 순서: 발급 빈도 → 챗봇 조회 → 도메인 형식·허용 목록 → 운영 상태 → 출입증 발급
// 한계: parentOrigin은 요청 본문 값이라 브라우저 밖에서는 조작 가능 → 실제 방어는 iframe CSP frame-ancestors (#30 PR 2)
@Service
public class WidgetSessionService {

    private final InMemoryWidgetRateLimiter rateLimiter;
    private final ChatbotService chatbotService;
    private final OriginNormalizer originNormalizer;
    private final WidgetTokenService tokenService;

    public WidgetSessionService(InMemoryWidgetRateLimiter rateLimiter, ChatbotService chatbotService,
                                OriginNormalizer originNormalizer, WidgetTokenService tokenService) {
        this.rateLimiter = rateLimiter;
        this.chatbotService = chatbotService;
        this.originNormalizer = originNormalizer;
        this.tokenService = tokenService;
    }

    public WidgetSessionView issue(String publicId, String parentOrigin, String clientIp) {
        // DB 조회 전에 막음 → 반복 요청이 DB 부하로 이어지지 않게
        rateLimiter.checkSessionIssue(clientIp);

        WidgetBotView bot = chatbotService.findWidgetBot(publicId); // 없으면 404
        String origin = normalizeOrNotAllowed(parentOrigin);
        if (!bot.allowedOrigins().contains(origin)) {
            throw new BusinessException(WidgetErrorCode.ORIGIN_NOT_ALLOWED);
        }
        // 도메인 확인 뒤에 상태를 봄 → 허용되지 않은 사이트에는 챗봇이 꺼졌는지도 알려 주지 않음
        if (!bot.serviceAvailable()) {
            throw new BusinessException(WidgetErrorCode.BOT_UNAVAILABLE);
        }

        IssuedWidgetToken issued = tokenService.issue(bot.botId(), publicId, origin);
        return new WidgetSessionView(issued.token(), issued.expiresAt(), bot.publicSettings());
    }

    // 형식이 틀린 주소도 결국 허용되지 않은 사이트 → 400이 아닌 403으로 통일
    private String normalizeOrNotAllowed(String parentOrigin) {
        try {
            return originNormalizer.normalize(parentOrigin);
        } catch (BusinessException e) {
            if (e.errorCode() == ChatbotErrorCode.INVALID_ORIGIN) {
                throw new BusinessException(WidgetErrorCode.ORIGIN_NOT_ALLOWED);
            }
            throw e;
        }
    }
}
