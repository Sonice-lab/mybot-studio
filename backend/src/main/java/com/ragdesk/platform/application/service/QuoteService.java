package com.ragdesk.platform.application.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.application.dto.JobDetail.QuoteView;
import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.entity.Quote;
import com.ragdesk.platform.application.entity.WorkEvent;
import com.ragdesk.platform.application.error.ApplicationErrorCode;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.application.repository.QuoteRepository;
import com.ragdesk.platform.application.repository.SubmissionRepository;
import com.ragdesk.platform.application.repository.WorkEventRepository;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.entity.TestQuestionKind;
import com.ragdesk.platform.knowledge.service.TestQuestionService;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import com.ragdesk.platform.payment.service.ProductionPaymentQueryService;
import com.ragdesk.platform.support.service.RoomAssignmentService;
import com.ragdesk.platform.support.service.SupportRoomService;
import com.ragdesk.platform.support.service.WorkEventSignalService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class QuoteService {

    private static final int INITIAL_QUOTE_VERSION = 1;
    private static final Duration QUOTE_VALIDITY = Duration.ofDays(7);
    private static final String CURRENCY = "KRW";

    private final AccountService accountService;
    private final RoomAssignmentService roomAssignmentService;
    private final SupportRoomService supportRoomService;
    private final ProductionJobRepository productionJobRepository;
    private final SubmissionRepository submissionRepository;
    private final QuoteRepository quoteRepository;
    private final WorkEventRepository workEventRepository;
    private final TestQuestionService testQuestionService;
    private final ProductionPaymentQueryService productionPaymentQueryService;
    private final NotificationService notificationService;
    private final WorkEventSignalService workEventSignalService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<QuoteView> listHistory(LoginUser actor, Long jobId) {
        if (actor == null) {
            throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
        }

        Long roomId = productionJobRepository.findRoomIdByJobId(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        supportRoomService.requireRoomAccess(roomId, actor);

        return quoteRepository.findByJobIdOrderByCreatedAtDescIdDesc(jobId)
            .stream()
            .map(this::toQuoteView)
            .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public QuoteView offer(
        LoginUser actor,
        Long jobId,
        Long submissionId,
        long amount,
        String reason
    ) {
        accountService.requireActiveAdmin(actor);
        if (submissionId == null || amount <= 0 || reason == null || reason.isBlank()) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        Long roomId = productionJobRepository.findRoomIdByJobId(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        roomAssignmentService.claimForAction(actor, roomId);

        ProductionJob job = productionJobRepository.findByIdForUpdate(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        if (job.getStatus() != ProductionJobStatus.REVIEWING
            || !submissionId.equals(job.getCurrentSubmissionId())) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        submissionRepository.findById(submissionId)
            .filter(submission -> jobId.equals(submission.getJobId()))
            .orElseThrow(() -> new BusinessException(CommonErrorCode.INVALID_STATE));

        if (productionPaymentQueryService.hasUnresolvedOrder(jobId)) {
            throw new BusinessException(ApplicationErrorCode.PAYMENT_PENDING);
        }

        if (job.getCurrentQuoteId() != null || quoteRepository.existsByJobId(jobId)) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        boolean outsideQuestionHasExpectedPages = testQuestionService.findForTest(submissionId)
            .stream()
            .filter(question -> question.getKind() == TestQuestionKind.OUTSIDE)
            .anyMatch(question -> question.getExpectedPages() != null
                && !question.getExpectedPages().isEmpty());

        if (outsideQuestionHasExpectedPages) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        Long workspaceId = supportRoomService.requireWorkspaceId(roomId);
        Long customerId = accountService.requireWorkspaceOwnerId(workspaceId);
        Instant expiresAt = clock.instant()
            .truncatedTo(ChronoUnit.MICROS)
            .plus(QUOTE_VALIDITY);

        Quote quote = quoteRepository.save(Quote.offer(
            jobId,
            submissionId,
            INITIAL_QUOTE_VERSION,
            amount,
            reason,
            actor.id(),
            expiresAt
        ));

        job.changeCurrentQuote(quote.getId());
        job.changeStatus(ProductionJobStatus.QUOTED);

        WorkEvent event = workEventRepository.save(
            WorkEvent.quoteRegistered(jobId, actor.id(), quote.getId())
        );

        notificationService.recordOnce(
            customerId,
            event.getEventKey(),
            NotificationType.QUOTE_OFFERED,
            new NotificationTarget(NotificationTargetType.QUOTE, quote.getId()),
            "제작 견적이 등록되었습니다."
        );

        workEventSignalService.appendWorkEventSignal(roomId, jobId);

        return toQuoteView(quote);
    }

    private QuoteView toQuoteView(Quote quote) {
        return new QuoteView(
            quote.getId().toString(),
            quote.getJobId().toString(),
            quote.getSubmissionId().toString(),
            quote.getAmount(),
            CURRENCY,
            quote.getReason(),
            quote.getStatus().name(),
            quote.getExpiresAt(),
            quote.getAgreedAt()
        );
    }
}
