package com.ragdesk.platform.knowledge.config;

import com.ragdesk.platform.knowledge.service.GenerationDispatcher;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

// 생성 실행 재확인 스케줄 (#42): 서버 켤 때 한 번(initialDelay = 0) + 이전 실행이 끝나고 1분마다
// 커밋 후 신호(GenerationDispatcher.onQueued)를 놓쳐도 DB의 QUEUED를 기준으로 결국 실행되게 함
// app.generation.scheduler.enabled=false면 켜지 않음 (테스트: 다른 테스트의 실행을 집어 가지 않게)
// 단일 인스턴스 전제. 여러 대로 늘려도 claim이 중복 실행은 막지만 같은 실행을 여러 대가 시도함
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "app.generation.scheduler", name = "enabled", havingValue = "true", matchIfMissing = true)
class GenerationSchedulingConfig {

    private final GenerationDispatcher generationDispatcher;

    GenerationSchedulingConfig(GenerationDispatcher generationDispatcher) {
        this.generationDispatcher = generationDispatcher;
    }

    @Scheduled(initialDelayString = "PT0S", fixedDelayString = "PT1M")
    void resubmitQueuedRuns() {
        generationDispatcher.resubmitQueued();
    }
}
