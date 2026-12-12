package com.ragdesk.platform.application.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.application.dto.JobView;
import com.ragdesk.platform.application.dto.SubmissionMetadata;
import com.ragdesk.platform.application.dto.SubmissionResult;
import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.entity.WorkEvent;
import com.ragdesk.platform.application.error.ApplicationErrorCode;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.application.repository.WorkEventRepository;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.external.storage.FileStorage;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import com.ragdesk.platform.payment.service.ProductionPaymentQueryService;
import com.ragdesk.platform.support.service.RoomAssignmentService;
import com.ragdesk.platform.support.service.SupportRoomService;
import com.ragdesk.platform.support.service.WorkEventSignalService;
import java.io.IOException;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Slf4j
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
    private final SubmissionPdfValidator submissionPdfValidator;
    private final FileStorage fileStorage;
    private final SubmissionTx submissionTx;
    private final ProductionPaymentQueryService productionPaymentQueryService;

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

    @Transactional
    public JobView requestRevision(LoginUser actor, Long jobId, String reason) {
        accountService.requireActiveAdmin(actor);

        Long roomId = productionJobRepository.findRoomIdByJobId(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        roomAssignmentService.claimForAction(actor, roomId);

        ProductionJob job = productionJobRepository.findByIdForUpdate(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        JobTransitionPolicy.requireRevisionRequest(job.getStatus());

        Long currentSubmissionId = job.getCurrentSubmissionId();
        if (currentSubmissionId == null) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        Long workspaceId = supportRoomService.requireWorkspaceId(roomId);
        Long customerId = accountService.requireWorkspaceOwnerId(workspaceId);

        job.changeStatus(ProductionJobStatus.REVISION_REQUIRED);
        WorkEvent event = workEventRepository.save(WorkEvent.revisionRequested(
            jobId, actor.id(), currentSubmissionId, reason.strip()
        ));

        notificationService.recordOnce(
            customerId,
            event.getEventKey(),
            NotificationType.REVISION_REQUESTED,
            new NotificationTarget(NotificationTargetType.PRODUCTION_JOB, jobId),
            "제출한 자료에 보완 요청이 있습니다."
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
            "자료 보완 필요",
            actor.id().toString(),
            job.getCreatedAt(),
            job.getUpdatedAt()
        );
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public JobView cancelJob(LoginUser customer, Long jobId, String reason) {
        Long customerWorkspaceId = accountService.requireWorkspace(customer);

        Long roomId = productionJobRepository.findRoomIdByJobId(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        Long jobWorkspaceId = supportRoomService.requireWorkspaceId(roomId);
        if (!customerWorkspaceId.equals(jobWorkspaceId)) {
            throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }

        ProductionJob job = productionJobRepository.findByIdForUpdate(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        ProductionJobStatus fromStatus = job.getStatus();
        JobTransitionPolicy.requireCancelable(fromStatus, job.getPaidPaymentId());

        if (productionPaymentQueryService.hasUnresolvedOrder(jobId)) {
            throw new BusinessException(ApplicationErrorCode.PAYMENT_PENDING);
        }

        String normalizedReason = reason == null || reason.isBlank()
            ? null
            : reason.strip();

        job.cancel();
        workEventRepository.save(
            WorkEvent.jobCanceled(jobId, customer.id(), fromStatus, normalizedReason)
        );

        productionJobRepository.flush();
        Long assignedAdminId = supportRoomService.findAssignedAdminId(roomId);
        workEventSignalService.appendWorkEventSignal(roomId, jobId);

        return new JobView(
            job.getId().toString(),
            job.getKind(),
            job.getBotId().toString(),
            roomId.toString(),
            job.getStatus(),
            "신청 취소",
            assignedAdminId == null ? null : assignedAdminId.toString(),
            job.getCreatedAt(),
            job.getUpdatedAt()
        );
    }

    @Transactional(propagation = Propagation.NEVER)
    public SubmissionResult submit(
        LoginUser customer,
        Long jobId,
        MultipartFile file,
        SubmissionMetadata metadata
    ) {
        UploadedPdf uploadedPdf = prepareAndUpload(customer, jobId, file);

        try {
            return submissionTx.save(
                customer.id(),
                metadata,
                uploadedPdf,
                () -> deletePdfAfterRollback(uploadedPdf.objectKey())
            );
        } catch (CannotCreateTransactionException exception) {
            // 트랜잭션이 시작되지 않으면 롤백 콜백도 등록되지 않는다.
            deleteUploadedPdf(uploadedPdf.objectKey(), exception);
            throw exception;
        }
    }

    private void deletePdfAfterRollback(String objectKey) {
        try {
            fileStorage.delete(objectKey);
        } catch (RuntimeException cleanupFailure) {
            log.error(
                "제출 저장 롤백 후 PDF 삭제에 실패했습니다. objectKey={}",
                objectKey,
                cleanupFailure
            );
        }
    }

    private ProductionJob requireSubmittableCustomerJob(LoginUser customer, Long jobId) {
        Long customerWorkspaceId = accountService.requireWorkspace(customer);

        ProductionJob job = productionJobRepository.findById(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        Long jobWorkspaceId = supportRoomService.requireWorkspaceId(job.getRoomId());
        if (!customerWorkspaceId.equals(jobWorkspaceId)) {
            throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }

        JobTransitionPolicy.requireSubmittable(job.getStatus());
        return job;
    }

    private UploadedPdf prepareAndUpload(LoginUser customer, Long jobId, MultipartFile file) {
        ProductionJob job = requireSubmittableCustomerJob(customer, jobId);
        int pageCount = submissionPdfValidator.validate(file);

        String objectKey = "submissions/" + UUID.randomUUID() + ".pdf";
        String fileName = displayFileName(file.getOriginalFilename());
        MessageDigest digest = newSha256Digest();

        boolean storeStarted = false;
        try (DigestInputStream input = new DigestInputStream(file.getInputStream(), digest)) {
            storeStarted = true;
            fileStorage.store(objectKey, input);

            return new UploadedPdf(
                job.getId(),
                job.getStatus(),
                job.getCurrentSubmissionId(),
                objectKey,
                fileName,
                file.getSize(),
                pageCount,
                digest.digest()
            );
        } catch (IOException exception) {
            if (storeStarted) {
                deleteUploadedPdf(objectKey, exception);
            }
            throw new IllegalStateException("제출 PDF를 읽는 중 오류가 발생했습니다.", exception);
        } catch (RuntimeException exception) {
            if (storeStarted) {
                deleteUploadedPdf(objectKey, exception);
            }
            throw exception;
        }
    }

    private void deleteUploadedPdf(String objectKey, Throwable originalFailure) {
        try {
            fileStorage.delete(objectKey);
        } catch (RuntimeException cleanupFailure) {
            originalFailure.addSuppressed(cleanupFailure);
        }
    }

    private static MessageDigest newSha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256을 초기화할 수 없습니다.", exception);
        }
    }

    private static String displayFileName(String originalFilename) {
        if (originalFilename == null) {
            return "submission.pdf";
        }

        String path = originalFilename.replace('\\', '/');
        String basename = path.substring(path.lastIndexOf('/') + 1)
            .replaceAll("\\p{Cntrl}", "")
            .strip();

        if (basename.isBlank() || ".".equals(basename) || "..".equals(basename)) {
            return "submission.pdf";
        }

        int end = basename.offsetByCodePoints(
            0, Math.min(255, basename.codePointCount(0, basename.length()))
        );
        return basename.substring(0, end);
    }
}
