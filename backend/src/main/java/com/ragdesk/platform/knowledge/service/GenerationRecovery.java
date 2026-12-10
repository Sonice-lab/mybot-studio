package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.knowledge.entity.GenerationRunStatus;
import com.ragdesk.platform.knowledge.repository.GenerationRunRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;

// 재기동 복구 (#42): 서버가 꺼질 때 실행 중이던 생성 실행은 이어서 할 스레드가 없음 → 켜질 때 실패로 끝냄
// 작업은 GENERATION_FAILED가 되어 운영자가 재시도할 수 있음. 반쯤 만든 결과가 섞이지 않게 이어서 하지 않음
// 이번 서버가 켜지기 "전에" 시작한 것만: 1분 재확인 스케줄러가 켜지자마자 새로 시작한 실행은 건드리지 않게
// 단일 인스턴스 전제. 여러 대면 다른 서버가 실행 중인 것을 실패로 만듦
@Slf4j
@Component
public class GenerationRecovery {

    static final String INTERRUPTED_BY_RESTART = "INTERRUPTED_BY_RESTART";

    private final GenerationRunRepository generationRunRepository;
    private final GenerationTx generationTx;
    private final Instant bootedAt;

    public GenerationRecovery(GenerationRunRepository generationRunRepository, GenerationTx generationTx, Clock clock) {
        this.generationRunRepository = generationRunRepository;
        this.generationTx = generationTx;
        this.bootedAt = clock.instant();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void failInterrupted() {
        for (Long runId : generationRunRepository.findIdsByStatusAndStartedBefore(GenerationRunStatus.RUNNING, bootedAt)) {
            try {
                generationTx.fail(runId, INTERRUPTED_BY_RESTART);
                log.warn("생성 실행 {} 재기동으로 중단되어 실패 처리", runId);
            } catch (RuntimeException e) {
                // 작업이 GENERATING이 아닌 경우(그 사이 환불 등) → 실행은 RUNNING으로 남음. 하나 때문에 나머지를 멈추지 않음
                log.error("생성 실행 {} 재기동 복구 실패", runId, e);
            }
        }
    }
}
