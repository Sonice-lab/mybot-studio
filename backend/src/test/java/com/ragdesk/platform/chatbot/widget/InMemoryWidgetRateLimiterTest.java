package com.ragdesk.platform.chatbot.widget;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class InMemoryWidgetRateLimiterTest {

    // 분이 막 시작된 시각 (창 경계 계산을 단순하게)
    private static final Instant START = Instant.parse("2026-12-09T03:00:00Z");
    private static final String IP = "203.0.113.1";

    private final MovableClock clock = new MovableClock(START);
    private final InMemoryWidgetRateLimiter limiter = new InMemoryWidgetRateLimiter(clock);

    @Test
    void tokenAllowsTenQuestionsPerMinute() {
        repeat(10, () -> limiter.checkQuestion("token-a", IP));

        expectRateLimited(() -> limiter.checkQuestion("token-a", IP));
    }

    @Test
    void tokensAreCountedSeparately() {
        repeat(10, () -> limiter.checkQuestion("token-a", IP));

        assertThatCode(() -> limiter.checkQuestion("token-b", IP)).doesNotThrowAnyException();
    }

    @Test
    void ipAllowsThirtyQuestionsAcrossTokens() {
        // 출입증을 바꿔 가며 보내도 같은 IP는 30회까지
        for (int i = 0; i < 30; i++) {
            String token = "token-" + (i / 10);
            limiter.checkQuestion(token, IP);
        }

        expectRateLimited(() -> limiter.checkQuestion("token-new", IP));
        assertThatCode(() -> limiter.checkQuestion("token-new", "198.51.100.7")).doesNotThrowAnyException();
    }

    @Test
    void blockedTokenDoesNotUseIpQuota() {
        repeat(10, () -> limiter.checkQuestion("token-a", IP));
        repeat(5, () -> expectRateLimited(() -> limiter.checkQuestion("token-a", IP)));

        // IP는 10회만 썼으므로 다른 출입증으로 20회 더 가능
        for (int i = 0; i < 20; i++) {
            String token = "token-" + (i / 10 + 1);
            assertThatCode(() -> limiter.checkQuestion(token, IP)).doesNotThrowAnyException();
        }
    }

    @Test
    void nextMinuteResets() {
        repeat(10, () -> limiter.checkQuestion("token-a", IP));

        clock.set(START.plusSeconds(59));
        expectRateLimited(() -> limiter.checkQuestion("token-a", IP));

        clock.set(START.plusSeconds(60));
        assertThatCode(() -> limiter.checkQuestion("token-a", IP)).doesNotThrowAnyException();
    }

    @Test
    void sessionIssueIsCountedSeparatelyFromQuestions() {
        repeat(10, () -> limiter.checkSessionIssue(IP));
        expectRateLimited(() -> limiter.checkSessionIssue(IP));

        // 발급 한도를 다 써도 질문 한도는 그대로
        assertThatCode(() -> limiter.checkQuestion("token-a", IP)).doesNotThrowAnyException();
    }

    @Test
    void oldWindowsAreRemovedAfterMinutePasses() {
        repeat(5, () -> limiter.checkQuestion("token-a", IP));
        assertThat(limiter.trackedKeys()).isEqualTo(2); // 출입증 키 + IP 키

        clock.advance(Duration.ofMinutes(1));
        limiter.checkSessionIssue("198.51.100.7");

        assertThat(limiter.trackedKeys()).isEqualTo(1); // 지난 분의 키 2개는 지워지고 새 키만
    }

    @Test
    void concurrentRequestsPassExactlyLimit() throws Exception {
        int threads = 50;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        limiter.checkQuestion("token-a", IP);
                        return true;
                    } catch (BusinessException e) {
                        return false;
                    }
                }));
            }
            ready.await();
            go.countDown(); // 50개를 동시에 출발

            int passed = 0;
            for (Future<Boolean> result : results) {
                if (result.get(10, TimeUnit.SECONDS)) {
                    passed++;
                }
            }
            assertThat(passed).isEqualTo(InMemoryWidgetRateLimiter.QUESTIONS_PER_TOKEN);
        } finally {
            pool.shutdownNow();
        }
    }

    private static void repeat(int times, Executable action) {
        for (int i = 0; i < times; i++) {
            assertThatCode(action::execute).doesNotThrowAnyException();
        }
    }

    private static void expectRateLimited(Executable action) {
        assertThatThrownBy(action::execute)
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.RATE_LIMITED));
    }
}
