package com.ragdesk.platform.board.service;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

// 댓글 연속 작성 제한: 회원별 분당 5건 (API-10-07, 상세설계 부록 C.2)
// 서버 메모리 방식이라 서버 1대 전제 (기존 채팅 전송 제한과 같은 방식). 서버를 다시 시작하면 기록이 사라진다
// shortcut: 서버 1대 전제의 메모리 제한. 서버를 2대 이상으로 늘리면 서버마다 따로 세므로 DB·공용 저장소 기반으로 바꾼다
@Component
public class BoardCommentRateLimiter {

    static final int MAX_COMMENTS = 5;
    private static final Duration WINDOW = Duration.ofSeconds(60);

    private final Clock clock;
    private final Map<Long, Deque<Instant>> attemptsByMember = new HashMap<>();
    private Instant nextCleanupAt = Instant.MIN;

    public BoardCommentRateLimiter(Clock clock) {
        this.clock = clock;
    }

    // 한도 안이면 이번 시도를 기록하고, 넘으면 429 RATE_LIMITED
    public synchronized void check(Long memberId) {
        Instant now = clock.instant();
        Instant cutoff = now.minus(WINDOW);

        // 1분에 한 번, 오래 쓰지 않은 회원의 기록을 정리해 메모리가 계속 늘지 않게 한다
        if (!now.isBefore(nextCleanupAt)) {
            attemptsByMember.values().removeIf(attempts -> attempts.isEmpty() || !attempts.getLast().isAfter(cutoff));
            nextCleanupAt = now.plus(WINDOW);
        }

        Deque<Instant> attempts = attemptsByMember.computeIfAbsent(memberId, ignored -> new ArrayDeque<>());
        while (!attempts.isEmpty() && !attempts.getFirst().isAfter(cutoff)) {
            attempts.removeFirst();
        }

        if (attempts.size() >= MAX_COMMENTS) {
            throw new BusinessException(CommonErrorCode.RATE_LIMITED);
        }
        attempts.addLast(now);
    }
}
