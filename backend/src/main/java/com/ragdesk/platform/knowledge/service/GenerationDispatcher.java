package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.knowledge.entity.GenerationRunStatus;
import com.ragdesk.platform.knowledge.repository.GenerationRunRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.data.domain.PageRequest;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;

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
    private final GenerationRunRepository generationRunRepository;
    private final ThreadPoolTaskExecutor executor;

    public GenerationDispatcher(GenerationWorker generationWorker, GenerationRunRepository generationRunRepository) {
        this.generationWorker = generationWorker;
        this.generationRunRepository = generationRunRepository;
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

    // DB에 QUEUED로 남은 실행을 다시 맡김 (신호를 놓쳤거나, 대기열이 꽉 찼거나, 재시작으로 메모리 대기열이 사라진 경우)
    // 1분마다 GenerationSchedulingConfig가 부름. 이미 대기열에 있는 실행이 또 들어가도 claim이 한 번만 실행되게 막음
    // shortcut: 한 번에 대기열 크기만큼만 가져옴. 대기 중인 실행이 계속 다시 들어가 중복이 쌓일 수 있음 → 문제 되면 대기열 여유만큼만 가져오기
    public void resubmitQueued() {
        List<Long> queuedIds = generationRunRepository.findIdsByStatus(
            GenerationRunStatus.QUEUED, PageRequest.of(0, QUEUE_CAPACITY));
        queuedIds.forEach(this::submit);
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
