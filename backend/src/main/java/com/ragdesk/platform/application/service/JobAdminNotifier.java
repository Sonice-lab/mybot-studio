package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import com.ragdesk.platform.support.service.SupportRoomService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

// 제작 작업과 관련된 운영자 알림 보내기
// - 담당 운영자가 있으면 그 운영자에게만, 없으면 활성 운영자 전원에게 (자료 제출 알림과 같은 규칙)
// - 문구 끝에 "(고객 이름 · 제작 #번호)"를 붙여 어떤 건인지 알 수 있게 함
// - 반드시 부르는 쪽의 @Transactional 안에서 호출 (NotificationService 규칙)
// - eventKey는 그 업무에서 한 번만 생기는 값으로 만들 것 (같은 값으로 다시 불러도 1건만 남음)
@Component
@RequiredArgsConstructor
public class JobAdminNotifier {

    private final ProductionJobRepository productionJobRepository;
    private final SupportRoomService supportRoomService;
    private final NotificationService notificationService;
    private final JobNotificationLabeler jobNotificationLabeler;

    public void notifyAssignedOrAll(Long jobId, String eventKey, NotificationType type, String message) {
        ProductionJob job = productionJobRepository.findById(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        NotificationTarget target = new NotificationTarget(NotificationTargetType.PRODUCTION_JOB, jobId);
        String summary = message + " (" + jobNotificationLabeler.label(jobId, job.getBotId()) + ")";

        Long assignedAdminId = supportRoomService.findAssignedAdminId(job.getRoomId());
        if (assignedAdminId == null) {
            notificationService.recordOnceForActiveAdmins(eventKey, type, target, summary);
            return;
        }
        notificationService.recordOnce(assignedAdminId, eventKey, type, target, summary);
    }
}
