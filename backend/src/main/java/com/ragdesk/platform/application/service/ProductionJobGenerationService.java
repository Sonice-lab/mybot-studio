package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.support.service.WorkEventSignalService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.application.entity.WorkEvent;
import com.ragdesk.platform.application.repository.WorkEventRepository;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import com.ragdesk.platform.support.service.SupportRoomService;
import java.time.Clock;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class ProductionJobGenerationService {

    private final EntityManager entityManager;
    // 변경 신호는 호출자 트랜잭션의 커밋이 성공한 뒤 현재 상담방 토픽으로 발행된다.
    private final WorkEventSignalService workEventSignalService;
    private final WorkEventRepository workEventRepository;
    // 상담방의 워크스페이스와 소유 고객은 각 모듈의 공개 서비스로 확인한다.
    private final SupportRoomService supportRoomService;
    private final AccountService accountService;
    private final NotificationService notificationService;
    private final Clock clock;

    public ProductionJobGenerationService(
        EntityManager entityManager,
        WorkEventSignalService workEventSignalService,
        WorkEventRepository workEventRepository,
        SupportRoomService supportRoomService,
        AccountService accountService,
        NotificationService notificationService,
        Clock clock
    ) {
        this.entityManager = entityManager;
        this.workEventSignalService = workEventSignalService;
        this.workEventRepository = workEventRepository;
        this.supportRoomService = supportRoomService;
        this.accountService = accountService;
        this.notificationService = notificationService;
        this.clock = clock;
    }

    public void markGenerating(Long jobId) {
        transition(jobId, ProductionJobStatus.GENERATING);
    }

    public void markTesting(Long jobId) {
        transition(jobId, ProductionJobStatus.TESTING);
    }

    public void markGenerationFailed(Long jobId) {
        transition(jobId, ProductionJobStatus.GENERATION_FAILED);
    }

    public void markInspection(Long jobId) {
        transition(jobId, ProductionJobStatus.INSPECTION);
    }

    public void markTestFailed(Long jobId) {
        transition(jobId, ProductionJobStatus.TEST_FAILED);
    }

    public void markRetesting(Long jobId) {
        transition(jobId, ProductionJobStatus.TESTING, JobTransitionPolicy::requireRetestTransition);
    }

    private void transition(Long jobId, ProductionJobStatus target) {
        transition(jobId, target,
            current -> JobTransitionPolicy.requireGenerationTransition(current, target));
    }

    /**
     * #46 최초 승인 트랜잭션에서 제작 작업을 완료하고 이력과 고객 알림을 저장한다.
     *
     * 호출자는 활성 쓰기 트랜잭션에서 bot → room → job 순서로 잠금을 획득한다.
     * 잠금 아래 담당 운영자, 최신 제출본, 후보 지식·설정 및 최신 테스트 통과 여부를
     * 검증한 뒤 최초 승인 처리의 마지막 단계에서 이 메서드를 호출한다.
     * 작업의 COMPLETED 전이와 진행 슬롯 해제는 이 메서드가 담당한다.
     *
     * 상태 변경, 업무 이력, 고객 사이트 알림은 호출자의 승인 트랜잭션에 참여한다.
     * 승인 트랜잭션이 롤백되면 함께 롤백되며, WORK_CHANGED는 커밋 성공 후 발행된다.
     *
     * @param jobId 승인 대상 제작 작업 ID
     * @param adminId 최초 승인을 수행한 운영자 ID
     * @param knowledgeVersionId 승인한 후보 지식 버전 ID
     * @param testRunId 승인 근거가 된 테스트 실행 ID
     * @throws BusinessException 작업이 없으면 RESOURCE_NOT_FOUND,
     *     작업 상태가 INSPECTION이 아니면 INVALID_STATE
     */
    public void markCompleted(
        Long jobId,
        Long adminId,
        Long knowledgeVersionId,
        Long testRunId
    ) {
        // #46이 같은 트랜잭션에서 잠근 작업을 사용한다.
        // refresh()는 호출자가 같은 영속성 컨텍스트에서 반영한 변경을 덮어쓸 수 있다.
        ProductionJob job = entityManager.find(
            ProductionJob.class, jobId, LockModeType.PESSIMISTIC_WRITE
        );
        if (job == null) {
            throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }

        // 완료 요청이 반복되더라도 이미 COMPLETED인 작업에 이력이나 알림을 추가하지 않는다.
        JobTransitionPolicy.requireGenerationTransition(
            job.getStatus(), ProductionJobStatus.COMPLETED
        );

        Long roomId = job.getRoomId();
        Long workspaceId = supportRoomService.requireWorkspaceId(roomId);
        Long customerId = accountService.requireWorkspaceOwnerId(workspaceId);

        // 승인 근거는 호출자가 잠금 아래 검증한 후보 지식 버전과 테스트 실행을 그대로 기록한다.
        WorkEvent event = WorkEvent.jobCompleted(
            jobId, adminId, knowledgeVersionId, testRunId, clock.instant()
        );

        job.complete();
        workEventRepository.save(event);

        // 같은 고객과 작업에 대한 제작 완료 사이트 알림은 한 건만 남긴다.
        notificationService.recordOnce(
            customerId,
            "PRODUCTION_COMPLETED:job:" + jobId,
            NotificationType.PRODUCTION_COMPLETED,
            new NotificationTarget(NotificationTargetType.PRODUCTION_JOB, jobId),
            "챗봇 제작이 완료되었습니다."
        );

        // 상태·이력·알림을 저장한 트랜잭션이 커밋된 뒤에만 상담방에 변경 신호를 보낸다.
        workEventSignalService.appendWorkEventSignal(roomId, jobId);
    }

    private void transition(
        Long jobId,
        ProductionJobStatus target,
        Consumer<ProductionJobStatus> requireTransition
    ) {
        ProductionJob job = entityManager.find(ProductionJob.class, jobId);
        if (job == null) {
            throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }

        try {
            entityManager.refresh(job, LockModeType.PESSIMISTIC_WRITE);
        } catch (EntityNotFoundException exception) {
            throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }

        requireTransition.accept(job.getStatus());
        job.changeStatus(target);
        workEventSignalService.appendWorkEventSignal(job.getRoomId(), job.getId());
    }
}
