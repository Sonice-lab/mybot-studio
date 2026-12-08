package com.ragdesk.platform.chatbot.widget;

import org.springframework.stereotype.Component;

// WidgetRateLimiter 구현 전 임시 빈 — #30 실제 구현으로 교체하며 이 파일은 삭제합니다
// 모든 호출을 실패시킴 (제한 없이 통과시키면 운영에 남았을 때 AI 비용 폭주 위험)
@Component
class PendingWidgetRateLimiter implements WidgetRateLimiter {

    static final String NOT_IMPLEMENTED =
        "WidgetRateLimiter는 아직 구현 전입니다 (#30). 테스트에서는 가짜 구현을 사용하세요.";

    @Override
    public void checkQuestion(String tokenId, String clientIp) {
        throw new UnsupportedOperationException(NOT_IMPLEMENTED);
    }
}
