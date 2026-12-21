package com.ragdesk.platform.chatbot.widget;

import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

// 방문자 질문의 동시 AI 처리 제한 (#68, BR-BOT-02: 초기 10건). 서버 1대 기준 메모리 세마포어
// 자리를 잡았으면 반드시 release (QuestionFacade가 TX1부터 TX2까지 try/finally로 감쌈)
@Component
public class AiConcurrencyLimiter {

    private final Semaphore slots;

    public AiConcurrencyLimiter(@Value("${app.widget.ai-max-concurrency:10}") int maxConcurrency) {
        this.slots = new Semaphore(maxConcurrency);
    }

    // 기다리지 않음: 꽉 찼으면 바로 false → 방문자에게 잠시 후 다시 시도 안내
    public boolean tryAcquire() {
        return slots.tryAcquire();
    }

    public void release() {
        slots.release();
    }
}
