package com.ragdesk.platform.support.websocket;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ChatSendRateLimiter {

    private static final int MAX_SENDS = 20;
    private static final Duration WINDOW = Duration.ofSeconds(60);

    private final Clock clock;
    private final Map<Long, Deque<Instant>> attemptsByMember = new HashMap<>();
    private Instant nextCleanupAt = Instant.MIN;

    public synchronized void check(Long memberId) {
        Instant now = clock.instant();
        Instant cutoff = now.minus(WINDOW);

        if (!now.isBefore(nextCleanupAt)) {
            attemptsByMember.values().removeIf(attempts ->
                attempts.isEmpty() || !attempts.getLast().isAfter(cutoff)
            );
            nextCleanupAt = now.plus(WINDOW);
        }

        Deque<Instant> attempts =
            attemptsByMember.computeIfAbsent(memberId, ignored -> new ArrayDeque<>());

        while (!attempts.isEmpty() && !attempts.getFirst().isAfter(cutoff)) {
            attempts.removeFirst();
        }

        if (attempts.size() >= MAX_SENDS) {
            throw new BusinessException(CommonErrorCode.RATE_LIMITED);
        }

        attempts.addLast(now);
    }
}
