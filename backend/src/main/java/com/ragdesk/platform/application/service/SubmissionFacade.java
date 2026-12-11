package com.ragdesk.platform.application.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.application.dto.JobView;
import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.entity.WorkEvent;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.application.repository.WorkEventRepository;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import com.ragdesk.platform.support.service.RoomAssignmentService;
import com.ragdesk.platform.support.service.SupportRoomService;
import com.ragdesk.platform.support.service.WorkEventSignalService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SubmissionFacade {

    private final AccountService accountService;
    private final RoomAssignmentService roomAssignmentService;
    private final SupportRoomService supportRoomService;
    private final ProductionJobRepository productionJobRepository;
    private final WorkEventRepository workEventRepository;
    private final NotificationService notificationService;
    private final WorkEventSignalService workEventSignalService;

    @Transactional
    public JobView requestSubmission(LoginUser actor, Long jobId) {
        accountService.requireActiveAdmin(actor);

        Long roomId = productionJobRepository.findRoomIdByJobId(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        roomAssignmentService.claimForAction(actor, roomId);

        ProductionJob job = productionJobRepository.findByIdForUpdate(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        JobTransitionPolicy.requireSubmissionRequest(job.getStatus());

        Long workspaceId = supportRoomService.requireWorkspaceId(roomId);
        Long customerId = accountService.requireWorkspaceOwnerId(workspaceId);

        job.changeStatus(ProductionJobStatus.SUBMISSION_REQUIRED);
        WorkEvent event = workEventRepository.save(
            WorkEvent.submissionRequested(jobId, actor.id())
        );

        notificationService.recordOnce(
            customerId,
            event.getEventKey(),
            NotificationType.SUBMISSION_REQUESTED,
            new NotificationTarget(NotificationTargetType.PRODUCTION_JOB, jobId),
            "제작에 필요한 자료를 제출해 주세요."
        );

        // DB가 생성한 updatedAt을 응답에 반영한다.
        productionJobRepository.flush();
        workEventSignalService.appendWorkEventSignal(roomId, jobId);

        return new JobView(
            job.getId().toString(),
            job.getKind(),
            job.getBotId().toString(),
            roomId.toString(),
            job.getStatus(),
            "자료 제출 필요",
            actor.id().toString(),
            job.getCreatedAt(),
            job.getUpdatedAt()
        );
    }
}
