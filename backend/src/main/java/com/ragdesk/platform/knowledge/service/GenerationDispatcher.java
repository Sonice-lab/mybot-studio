package com.ragdesk.platform.knowledge.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

// 생성 실행을 백그라운드에서 돌림 (#42)
// 결제 확정 등 등록한 트랜잭션이 커밋된 뒤에만 실행 → 롤백된 실행은 돌지 않음
// 실행기는 생성 전용 (방문자 질문용과 분리). 빈으로 등록하지 않아 Spring 기본 실행기에 영향 없음
@Slf4j
@Component
public class GenerationDispatcher implements DisposableBean {

    // shortcut: 동시 2개·대기 100개 고정. 운영에서 부족하면 설정값으로 분리
    private static final int THREADS = 2;
    private static final int QUEUE_CAPACITY = 100;

    private final GenerationWorker generationWorker;
    private final ThreadPoolTaskExecutor executor;

    public GenerationDispatcher(GenerationWorker generationWorker) {
        this.generationWorker = generationWorker;
        this.executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("generation-");
        executor.setCorePoolSize(THREADS);
        executor.setMaxPoolSize(THREADS);
        executor.setQueueCapacity(QUEUE_CAPACITY);
        executor.initialize();
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onQueued(GenerationQueued event) {
        submit(event.runId());
    }

    // 실행기에 맡기고 바로 돌아옴. 대기열이 꽉 차면 버림 → DB에 QUEUED로 남아 1분 재확인 스케줄러가 다시 집음
    public void submit(Long runId) {
        try {
            executor.execute(() -> runSafely(runId));
        } catch (TaskRejectedException e) {
            log.warn("생성 실행 {} 실행기 대기열이 가득 차 나중에 다시 시도", runId);
        }
    }

    // Worker가 못 잡은 오류(DB 연결 끊김 등)가 스레드 밖으로 새지 않게 로그로 남김
    private void runSafely(Long runId) {
        try {
            generationWorker.run(runId);
        } catch (RuntimeException e) {
            log.error("생성 실행 {} 백그라운드 실행 중 오류", runId, e);
        }
    }

    @Override
    public void destroy() {
        executor.shutdown();
    }
}
