package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.knowledge.entity.TestRunStatus;
import com.ragdesk.platform.knowledge.repository.TestRunRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;

// 자동 테스트 재기동 복구 (#45): 서버가 꺼질 때 진행 중이던 테스트는 이어서 할 스레드가 없음 → 켜질 때 실패로 끝냄
// 안 끝내면 "진행 중" 슬롯이 남아 재테스트·질문 수정이 계속 막힘. 작업은 TEST_FAILED → 운영자가 재테스트
// shortcut: 단일 인스턴스 전제, 켜진 직후엔 새 테스트가 아직 없다고 봄(생성이 끝나야 시작). 여러 대면 시작 시각으로 거르기
@Slf4j
@Component
@RequiredArgsConstructor
public class AutoTestRecovery {

    private final TestRunRepository testRunRepository;
    private final AutoTestTx autoTestTx;

    @EventListener(ApplicationReadyEvent.class)
    public void failInterrupted() {
        for (Long testRunId : testRunRepository.findIdsByStatusIn(List.of(TestRunStatus.QUEUED, TestRunStatus.RUNNING))) {
            try {
                Long jobId = testRunRepository.findById(testRunId).orElseThrow().getJobId();
                autoTestTx.fail(jobId, testRunId, List.of());
                log.warn("자동 테스트 {} 재기동으로 중단되어 실패 처리", testRunId);
            } catch (RuntimeException e) {
                // 하나 때문에 나머지를 멈추지 않음
                log.error("자동 테스트 {} 재기동 복구 실패", testRunId, e);
            }
        }
    }
}
