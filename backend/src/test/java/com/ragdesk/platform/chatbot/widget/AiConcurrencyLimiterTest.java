package com.ragdesk.platform.chatbot.widget;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AiConcurrencyLimiterTest {

    @Test
    void 한도까지만_자리를_주고_돌려받으면_다시_준다() {
        AiConcurrencyLimiter limiter = new AiConcurrencyLimiter(2);

        assertThat(limiter.tryAcquire()).isTrue();
        assertThat(limiter.tryAcquire()).isTrue();
        assertThat(limiter.tryAcquire()).isFalse(); // 꽉 참 → 기다리지 않고 바로 거절

        limiter.release();
        assertThat(limiter.tryAcquire()).isTrue();
    }
}
