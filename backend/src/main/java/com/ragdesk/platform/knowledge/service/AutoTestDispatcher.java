package com.ragdesk.platform.knowledge.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

// 재테스트 채점을 백그라운드에서 돌림 (#45, API-05-06). 요청은 202로 바로 돌려주고 검색은 여기서
// 요청 트랜잭션이 커밋된 뒤에만 → 롤백된 재테스트는 돌지 않음 (GenerationDispatcher와 같은 방식)
// 생성 뒤 자동 테스트는 생성 스레드에서 바로 돌아서 여기를 거치지 않음
@Slf4j
@Component
public class AutoTestDispatcher implements DisposableBean {

    // shortcut: 동시 1개·대기 20개 고정. 운영자가 누르는 버튼이라 적음. 부족하면 설정값으로
    private static final int THREADS = 1;
    private static final int QUEUE_CAPACITY = 20;

    private final AutoTestService autoTestService;
    private final AutoTestTx autoTestTx;
    private final ThreadPoolTaskExecutor executor;

    public AutoTestDispatcher(AutoTestService autoTestService, AutoTestTx autoTestTx) {
        this.autoTestService = autoTestService;
        this.autoTestTx = autoTestTx;
        this.executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("auto-test-");
        executor.setCorePoolSize(THREADS);
        executor.setMaxPoolSize(THREADS);
        executor.setQueueCapacity(QUEUE_CAPACITY);
        executor.initialize();
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onQueued(AutoTestQueued event) {
        Long testRunId = event.started().testRunId();
        try {
            executor.execute(() -> {
                try {
                    autoTestService.execute(event.jobId(), event.started());
                } catch (RuntimeException e) {
                    log.error("자동 테스트 {} 백그라운드 실행 중 오류", testRunId, e);
                }
            });
        } catch (TaskRejectedException e) {
            // 대기열이 가득 참 → 실행을 실패로 끝내 "진행 중" 슬롯을 비움. 운영자가 다시 누르면 됨
            log.warn("자동 테스트 {} 실행기 대기열이 가득 차 실패 처리", testRunId);
            autoTestTx.failAfterCommit(event.jobId(), testRunId);
        }
    }

    @Override
    public void destroy() {
        executor.shutdown();
    }
}
