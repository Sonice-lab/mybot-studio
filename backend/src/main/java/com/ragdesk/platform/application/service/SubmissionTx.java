package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.dto.SubmissionMetadata;
import com.ragdesk.platform.application.dto.SubmissionResult;
import com.ragdesk.platform.application.dto.SubmissionView;
import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.entity.Submission;
import com.ragdesk.platform.application.entity.WorkEvent;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.application.repository.SubmissionRepository;
import com.ragdesk.platform.application.repository.WorkEventRepository;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.service.TestQuestionService;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import com.ragdesk.platform.support.service.SupportRoomService;
import com.ragdesk.platform.support.service.WorkEventSignalService;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
@RequiredArgsConstructor
public class SubmissionTx {

    private final ProductionJobRepository productionJobRepository;
    private final SubmissionRepository submissionRepository;
    private final WorkEventRepository workEventRepository;
    private final TestQuestionService testQuestionService;
    private final SupportRoomService supportRoomService;
    private final NotificationService notificationService;
    private final JobNotificationLabeler jobNotificationLabeler;
    private final WorkEventSignalService workEventSignalService;

    @Transactional
    public SubmissionResult save(
        Long customerId,
        SubmissionMetadata metadata,
        UploadedPdf uploadedPdf,
        Runnable deletePdfAfterRollback
    ) {
        TransactionSynchronizationManager.registerSynchronization(
            new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        deletePdfAfterRollback.run();
                    }
                }
            }
        );

        ProductionJob job = productionJobRepository.findByIdForUpdate(uploadedPdf.jobId())
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        ProductionJobStatus fromStatus = job.getStatus();
        JobTransitionPolicy.requireSubmittable(fromStatus);
        if (fromStatus != uploadedPdf.expectedStatus()
            || !Objects.equals(job.getCurrentSubmissionId(), uploadedPdf.expectedCurrentSubmissionId())) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        int nextVersion = submissionRepository.findLatestVersionByJobId(job.getId())
            .orElse(0) + 1;

        Submission submission = submissionRepository.save(Submission.create(
            job.getId(),
            nextVersion,
            uploadedPdf.objectKey(),
            uploadedPdf.fileName(),
            uploadedPdf.sizeBytes(),
            uploadedPdf.pageCount(),
            uploadedPdf.sha256(),
            metadata.siteName(),
            metadata.contactText(),
            metadata.contactUrl(),
            customerId
        ));

        job.changeCurrentSubmission(submission.getId());
        job.changeStatus(ProductionJobStatus.REVIEWING);

        testQuestionService.saveCustomerQuestions(
            submission.getId(), customerId, metadata.testQuestions()
        );

        WorkEvent event = workEventRepository.save(WorkEvent.submissionReceived(
            job.getId(), customerId, submission.getId(), fromStatus
        ));

        notifySubmissionReceived(job, event, fromStatus);
        workEventSignalService.appendWorkEventSignal(job.getRoomId(), job.getId());

        SubmissionView view = SubmissionView.from(
            submission,
            testQuestionService.findSubmissionQuestions(submission.getId())
        );
        return new SubmissionResult(view, job.getRoomId().toString());
    }

    private void notifySubmissionReceived(
        ProductionJob job,
        WorkEvent event,
        ProductionJobStatus fromStatus
    ) {
        Long assignedAdminId = supportRoomService.findAssignedAdminId(job.getRoomId());
        NotificationTarget target =
            new NotificationTarget(NotificationTargetType.PRODUCTION_JOB, job.getId());
        String summary = (fromStatus == ProductionJobStatus.REVISION_REQUIRED
            ? "고객이 보완 자료를 다시 제출했습니다."
            : "고객이 제작 자료를 제출했습니다.")
            + " (" + jobNotificationLabeler.label(job.getId(), job.getBotId()) + ")";

        if (assignedAdminId == null) {
            notificationService.recordOnceForActiveAdmins(
                event.getEventKey(), NotificationType.SUBMISSION_COMPLETED, target, summary
            );
            return;
        }

        notificationService.recordOnce(
            assignedAdminId,
            event.getEventKey(),
            NotificationType.SUBMISSION_COMPLETED,
            target,
            summary
        );
    }
}
