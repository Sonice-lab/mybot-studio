package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.entity.GenerationRun;
import com.ragdesk.platform.knowledge.entity.GenerationRunStatus;
import com.ragdesk.platform.knowledge.entity.KnowledgeVersion;
import com.ragdesk.platform.knowledge.repository.GenerationRunRepository;
import com.ragdesk.platform.knowledge.repository.KnowledgeVersionRepository;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

// 생성 실행의 짧은 트랜잭션들 (#42). 외부 호출(PDF·임베딩)은 이 밖의 GenerationWorker에서
// 메서드 하나 = 트랜잭션 하나
@Service
@RequiredArgsConstructor
@Transactional
public class GenerationTx {

    private final GenerationRunRepository generationRunRepository;
    private final KnowledgeVersionRepository knowledgeVersionRepository;
    private final NotificationService notificationService;
    private final Clock clock;

    // QUEUED → RUNNING. 이 호출만 실행권을 얻으면 true, 이미 누가 가져갔거나 종료됐으면 false
    public boolean claim(Long runId) {
        return generationRunRepository.claim(runId, clock.instant(),
            GenerationRunStatus.QUEUED, GenerationRunStatus.RUNNING) == 1;
    }

    // 성공: 실행 SUCCEEDED + 후보 지식 READY
    // - 실행이 RUNNING이 아니면(재기동 복구로 이미 실패 처리 등) INVALID_STATE
    public void finish(Long runId, int failedPages) {
        GenerationRun run = lockRun(runId);
        run.succeed(clock.instant());
        versionOf(run).markReady(failedPages);
    }

    // 실패: 실행 FAILED(error_code 기록) + 후보 지식 FAILED → 이 후보는 활성화되지 않음
    // 같은 트랜잭션에서 운영자 전원에게 알림 (실행마다 1건)
    // - 실행이 RUNNING이 아니면 INVALID_STATE
    public void fail(Long runId, String errorCode) {
        GenerationRun run = lockRun(runId);
        run.fail(errorCode, clock.instant());
        versionOf(run).markFailed();
        notificationService.recordOnceForActiveAdmins(
            "GENERATION_FAILED:run:" + runId,
            NotificationType.GENERATION_FAILED,
            new NotificationTarget(NotificationTargetType.PRODUCTION_JOB, run.getJobId()),
            "지식 생성 실패 (작업 " + run.getJobId() + ", " + run.getAttempt() + "회차): " + errorCode);
    }

    private GenerationRun lockRun(Long runId) {
        return generationRunRepository.findByIdForUpdate(runId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    private KnowledgeVersion versionOf(GenerationRun run) {
        return knowledgeVersionRepository.findById(run.getKnowledgeVersionId())
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }
}
