package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.application.service.JobNotificationLabeler;
import com.ragdesk.platform.application.service.ProductionJobGenerationService;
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
// 메서드 하나 = 트랜잭션 하나. 작업(주문서) 상태도 같은 트랜잭션에서 바꿔 둘이 어긋나지 않게 함
@Service
@RequiredArgsConstructor
@Transactional
public class GenerationTx {

    private final GenerationRunRepository generationRunRepository;
    private final KnowledgeVersionRepository knowledgeVersionRepository;
    private final ProductionJobGenerationService productionJobGenerationService;
    private final NotificationService notificationService;
    private final JobNotificationLabeler jobNotificationLabeler;
    private final Clock clock;

    // QUEUED → RUNNING + 작업 GENERATING. 이 호출만 실행권을 얻으면 true, 이미 누가 가져갔거나 종료됐으면 false
    // - 작업이 생성할 수 없는 상태(환불 중 등)면 INVALID_STATE → 전체 롤백, 실행은 QUEUED 그대로 → 호출자가 reject
    public boolean claim(Long runId) {
        boolean claimed = generationRunRepository.claim(runId, clock.instant(),
            GenerationRunStatus.QUEUED, GenerationRunStatus.RUNNING) == 1;
        if (claimed) {
            productionJobGenerationService.markGenerating(findRun(runId).getJobId());
        }
        return claimed;
    }

    // 성공: 실행 SUCCEEDED + 후보 지식 READY + 작업 TESTING
    // - 실행이 RUNNING이 아니면(재기동 복구로 이미 실패 처리 등) INVALID_STATE
    public void finish(Long runId, int failedPages) {
        GenerationRun run = lockRun(runId);
        run.succeed(clock.instant());
        versionOf(run).markReady(failedPages);
        productionJobGenerationService.markTesting(run.getJobId());
    }

    // 실패: 실행 FAILED(error_code 기록) + 후보 지식 FAILED + 작업 GENERATION_FAILED → 이 후보는 활성화되지 않음
    // 같은 트랜잭션에서 운영자 전원에게 알림 (실행마다 1건)
    // - 실행이 RUNNING이 아니면 INVALID_STATE
    public void fail(Long runId, String errorCode) {
        GenerationRun run = lockRun(runId);
        run.fail(errorCode, clock.instant());
        versionOf(run).markFailed();
        productionJobGenerationService.markGenerationFailed(run.getJobId());
        notifyAdmins(run, errorCode);
    }

    // claim이 작업 상태 때문에 거절됐을 때: 실행 QUEUED → FAILED + 후보 지식 FAILED + 알림
    // 작업은 생성 중이 아니었으니 건드리지 않음. 안 끝내면 스케줄러가 1분마다 같은 실행을 다시 집어 듦
    // - 실행이 QUEUED가 아니면(그 사이 다른 곳이 claim) INVALID_STATE
    public void reject(Long runId, String errorCode) {
        GenerationRun run = lockRun(runId);
        run.reject(errorCode, clock.instant());
        versionOf(run).markFailed();
        notifyAdmins(run, errorCode);
    }

    // 이번 실행이 만드는 후보 지식 버전 (청크를 붙일 버전 id, 원본 제출본 id를 얻을 때)
    @Transactional(readOnly = true)
    public KnowledgeVersion candidateVersion(Long runId) {
        return versionOf(findRun(runId));
    }

    private void notifyAdmins(GenerationRun run, String errorCode) {
        notificationService.recordOnceForActiveAdmins(
            "GENERATION_FAILED:run:" + run.getId(),
            NotificationType.GENERATION_FAILED,
            new NotificationTarget(NotificationTargetType.PRODUCTION_JOB, run.getJobId()),
            "지식 생성 실패 (" + jobNotificationLabeler.label(run.getJobId()) + ", " + run.getAttempt() + "회차): " + errorCode);
    }

    private GenerationRun findRun(Long runId) {
        return generationRunRepository.findById(runId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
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
