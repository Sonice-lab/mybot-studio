package com.ragdesk.platform.application.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.entity.Quote;
import com.ragdesk.platform.application.entity.WorkEvent;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.application.repository.QuoteRepository;
import com.ragdesk.platform.application.repository.WorkEventRepository;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.service.GenerationService;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import com.ragdesk.platform.support.service.SupportRoomService;
import com.ragdesk.platform.support.service.WorkEventSignalService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class ProductionPaymentCompletionService {

    private final ProductionJobRepository jobs;
    private final QuoteRepository quotes;
    private final WorkEventRepository workEvents;
    private final GenerationService generationService;
    private final WorkEventSignalService workEventSignalService;
    private final JobAdminNotifier jobAdminNotifier;
    private final NotificationService notificationService;
    private final SupportRoomService supportRoomService;
    private final AccountService accountService;

    public ProductionTarget lockTarget(Long quoteId, Long botId) {
        Long jobId = quotes.findJobIdByQuoteId(quoteId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        ProductionJob job = jobs.findByIdForUpdate(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        Quote quote = quotes.findByIdForUpdate(quoteId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        if (!job.getBotId().equals(botId) || !quote.getJobId().equals(jobId)) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        return new ProductionTarget(jobId, quoteId, quote.getSubmissionId());
    }

    public void complete(ProductionTarget target, Long paymentId) {
        ProductionJob job = jobs.findById(target.jobId())
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        if (job.getStatus() != ProductionJobStatus.QUOTED
            || job.getPaidPaymentId() != null
            || !target.quoteId().equals(job.getCurrentQuoteId())
            || !target.submissionId().equals(job.getCurrentSubmissionId())) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        job.recordPayment(paymentId);
        workEvents.save(WorkEvent.paymentConfirmed(job.getId(), paymentId));
        workEventSignalService.appendWorkEventSignal(job.getRoomId(), job.getId());
        // 운영자에게 결제 완료 알림: 위 상태 검사가 한 번만 통과하므로 결제당 1건 (웹훅·재조회가 겹쳐도 중복 없음)
        jobAdminNotifier.notifyAssignedOrAll(
            job.getId(),
            "PAYMENT_RECEIVED:payment:" + paymentId,
            NotificationType.PAYMENT_RECEIVED,
            "결제가 완료되어 챗봇 생성이 시작되었습니다."
        );
        // 고객(워크스페이스 소유자)에게 결제 완료 알림: 결제당 1건
        Long workspaceId = supportRoomService.requireWorkspaceId(job.getRoomId());
        Long customerId = accountService.requireWorkspaceOwnerId(workspaceId);
        notificationService.recordOnce(
            customerId,
            "PAYMENT_COMPLETED:payment:" + paymentId,
            NotificationType.PAYMENT_COMPLETED,
            new NotificationTarget(NotificationTargetType.PAYMENT, paymentId),
            "결제가 완료되었습니다. 챗봇 제작이 시작됩니다."
        );
        generationService.enqueueGeneration(job.getId(), job.getBotId(), target.submissionId());
    }

    public record ProductionTarget(Long jobId, Long quoteId, Long submissionId) {
    }
}
