package com.ragdesk.platform.board.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

// 분당 5건 제한을 시각을 움직여 가며 확인 (DB 없이)
class BoardCommentRateLimiterTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-16T03:00:00Z"));
    private final BoardCommentRateLimiter limiter = new BoardCommentRateLimiter(clock);

    @Test
    void allowsFiveThenRejectsTheSixthInTheSameMinute() {
        for (int i = 0; i < BoardCommentRateLimiter.MAX_COMMENTS; i++) {
            limiter.check(1L);
        }

        assertThatThrownBy(() -> limiter.check(1L))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.RATE_LIMITED));
    }

    @Test
    void limitIsPerMember() {
        for (int i = 0; i < BoardCommentRateLimiter.MAX_COMMENTS; i++) {
            limiter.check(1L);
        }

        limiter.check(2L); // 다른 회원은 영향을 받지 않는다
    }

    @Test
    void allowsAgainAfterTheWindowPasses() {
        for (int i = 0; i < BoardCommentRateLimiter.MAX_COMMENTS; i++) {
            limiter.check(1L);
        }

        clock.advance(Duration.ofSeconds(61));

        limiter.check(1L);
    }

    @Test
    void rejectedAttemptsDoNotExtendTheBlock() {
        for (int i = 0; i < BoardCommentRateLimiter.MAX_COMMENTS; i++) {
            limiter.check(1L);
        }
        clock.advance(Duration.ofSeconds(30));
        assertThatThrownBy(() -> limiter.check(1L)).isInstanceOf(BusinessException.class);

        // 처음 5건으로부터 60초가 지나면, 중간에 거절된 시도가 있었어도 풀린다
        clock.advance(Duration.ofSeconds(31));

        limiter.check(1L);
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
