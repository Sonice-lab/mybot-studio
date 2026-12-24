package com.ragdesk.platform.application.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.application.dto.JobView;
import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.WorkEvent;
import com.ragdesk.platform.application.error.ApplicationErrorCode;
import com.ragdesk.platform.application.error.InitialJobExistsException;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.application.repository.WorkEventRepository;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import com.ragdesk.platform.support.service.SupportRoomService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ProductionJobService {

    private final AccountService accountService;
    private final ChatbotService chatbotService;
    private final SupportRoomService supportRoomService;
    private final ProductionJobRepository productionJobRepository;
    private final WorkEventRepository workEventRepository;
    private final NotificationService notificationService;
    private final JobNotificationLabeler jobNotificationLabeler;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public JobView apply(LoginUser loginUser) {
        Long workspaceId = accountService.requireWorkspace(loginUser);
        accountService.lockWorkspace(workspaceId);
        accountService.requireNewWorkAllowed(loginUser); // 탈퇴 신청 후 신규 제작 차단 (#70). 잠금 순서 workspace → member

        productionJobRepository.findActiveInitialJob(workspaceId).ifPresent(existing -> {
            throw new InitialJobExistsException(existing.getId(), existing.getRoomId());
        });

        Long botId = chatbotService.createCandidateBot(workspaceId);
        Long roomId = supportRoomService.createProductionRoom(workspaceId, botId);
        ProductionJob job = productionJobRepository.save(
            ProductionJob.createInitial(botId, roomId));

        Long jobId = job.getId();
        workEventRepository.save(WorkEvent.jobApplied(jobId, loginUser.id()));

        notificationService.recordOnceForActiveAdmins(
            "job-applied:" + jobId,
            NotificationType.PRODUCTION_REQUESTED,
            new NotificationTarget(NotificationTargetType.PRODUCTION_JOB, jobId),
            "새로운 제작 신청이 접수되었습니다. (" + jobNotificationLabeler.label(jobId, botId) + ")"
        );

        return JobView.fromInitialApplication(job);
    }
}
