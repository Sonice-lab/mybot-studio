package com.ragdesk.platform.chatbot.widget;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

// 위젯 빈도 제한 (#30, API 명세 8장) — 1차: 단일 인스턴스, 메모리 (서버 재시작 시 초기화)
// 방식: 1분 고정 창. 창 경계에서 순간적으로 한도의 2배까지 통과할 수 있음 (비용 폭주 방지 목적에는 충분)
@Component
public class InMemoryWidgetRateLimiter implements WidgetRateLimiter {

    static final int QUESTIONS_PER_TOKEN = 10;
    static final int QUESTIONS_PER_IP = 30;
    static final int SESSIONS_PER_IP = 10;
    private static final long WINDOW_SECONDS = 60;

    // 키 앞에 용도를 붙여 같은 IP라도 질문·발급을 따로 셈
    private static final String QUESTION_TOKEN = "question-token:";
    private static final String QUESTION_IP = "question-ip:";
    private static final String SESSION_IP = "session-ip:";

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final AtomicLong lastSweptWindow = new AtomicLong(-1);
    private final Clock clock;

    public InMemoryWidgetRateLimiter(Clock clock) {
        this.clock = clock;
    }

    @Override
    public void checkQuestion(String tokenId, String clientIp) {
        long window = currentWindow();
        // 출입증에서 막히면 IP는 세지 않음 (같은 IP를 쓰는 다른 방문자의 한도를 깎지 않게)
        if (!tryAcquire(QUESTION_TOKEN + tokenId, QUESTIONS_PER_TOKEN, window)
            || !tryAcquire(QUESTION_IP + clientIp, QUESTIONS_PER_IP, window)) {
            throw new BusinessException(CommonErrorCode.RATE_LIMITED);
        }
    }

    // 세션 발급 API(API-06-13)에서 사용. 초과 → RATE_LIMITED (429)
    public void checkSessionIssue(String clientIp) {
        if (!tryAcquire(SESSION_IP + clientIp, SESSIONS_PER_IP, currentWindow())) {
            throw new BusinessException(CommonErrorCode.RATE_LIMITED);
        }
    }

    private long currentWindow() {
        long window = clock.instant().getEpochSecond() / WINDOW_SECONDS;
        sweepIfNewWindow(window);
        return window;
    }

    // compute는 같은 키에 대해 한 번에 하나씩만 실행됨 → 동시 요청이 와도 한도만큼만 통과
    private boolean tryAcquire(String key, int limit, long window) {
        boolean[] allowed = {false};
        windows.compute(key, (k, current) -> {
            if (current == null || current.index() != window) {
                allowed[0] = true;
                return new Window(window, 1);
            }
            if (current.count() < limit) {
                allowed[0] = true;
                return new Window(window, current.count() + 1);
            }
            return current; // 거절된 요청도 창이 끝날 때까지 막힌 상태 유지
        });
        return allowed[0];
    }

    // 분이 바뀐 뒤 첫 요청 하나만 지난 창을 지움 (compareAndSet으로 한 스레드만)
    private void sweepIfNewWindow(long window) {
        long last = lastSweptWindow.get();
        if (last < window && lastSweptWindow.compareAndSet(last, window)) {
            windows.values().removeIf(w -> w.index() < window);
        }
    }

    // 테스트용: 현재 기억 중인 키 수
    int trackedKeys() {
        return windows.size();
    }

    private record Window(long index, int count) {}
}
