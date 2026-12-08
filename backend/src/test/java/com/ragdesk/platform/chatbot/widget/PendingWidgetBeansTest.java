package com.ragdesk.platform.chatbot.widget;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

// 구현 전 임시 빈은 어떤 입력에도 통과시키지 않아야 함 (fail-closed)
class PendingWidgetBeansTest {

    @Test
    void verifyNeverPasses() {
        assertThatThrownBy(() -> new PendingWidgetTokenVerifier().verify("public-id", "Bearer token"))
            .isInstanceOf(UnsupportedOperationException.class)
            .hasMessage(PendingWidgetTokenVerifier.NOT_IMPLEMENTED);
    }

    @Test
    void checkQuestionNeverPasses() {
        assertThatThrownBy(() -> new PendingWidgetRateLimiter().checkQuestion("token-id", "203.0.113.1"))
            .isInstanceOf(UnsupportedOperationException.class)
            .hasMessage(PendingWidgetRateLimiter.NOT_IMPLEMENTED);
    }
}
