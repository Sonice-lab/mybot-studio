package com.ragdesk.platform.application.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.application.dto.JobDetail.QuoteView;
import com.ragdesk.platform.application.dto.PayableQuote;
import com.ragdesk.platform.application.entity.*;
import com.ragdesk.platform.application.error.ApplicationErrorCode;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.application.repository.QuoteRepository;
import com.ragdesk.platform.application.repository.SubmissionRepository;
import com.ragdesk.platform.application.repository.WorkEventRepository;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.dto.TestQuestionView;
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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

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

        if (!QuoteActionPolicy.canRegister(job.getStatus())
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

        if (hasInvalidOutsideQuestions(submissionId)) {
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
            new NotificationTarget(NotificationTargetType.PRODUCTION_JOB, jobId),
            "제작 견적이 등록되었습니다."
        );

        workEventSignalService.appendWorkEventSignal(roomId, jobId);

        return toQuoteView(quote);
    }

    /**
     * 제작 작업 상세 조회에서 견적 등록 가능 여부를 판단한다.
     * 실제 견적 등록 시에는 작업 잠금과 담당자 검증을 다시 수행한다.
     */
    @Transactional(readOnly = true)
    public boolean canRegisterQuoteForDisplay(
        Long jobId,
        ProductionJobStatus jobStatus,
        Long currentSubmissionId,
        Long currentQuoteId
    ) {
        return QuoteActionPolicy.canRegister(jobStatus)
            && currentSubmissionId != null
            && currentQuoteId == null
            && submissionRepository.existsByIdAndJobId(
            currentSubmissionId, jobId
        )
            && !quoteRepository.existsByJobId(jobId)
            && !productionPaymentQueryService.hasUnresolvedOrderForDisplay(jobId)
            && hasValidTestQuestionsForDisplay(currentSubmissionId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public QuoteView agree(LoginUser actor, Long quoteId) {
        if (actor == null) {
            throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
        }
        if (actor.role() != Role.CLIENT) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }

        Long jobId = requireJobIdByQuoteId(quoteId);
        Long roomId = productionJobRepository.findRoomIdByJobId(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        supportRoomService.requireRoomAccess(roomId, actor);

        LockedQuote locked = lockJobAndQuote(jobId, quoteId);
        ProductionJob job = locked.job();
        Quote quote = locked.quote();

        Instant now = clock.instant();
        requireCurrentUnexpiredQuote(job, quote, now);

        if (job.getStatus() != ProductionJobStatus.QUOTED) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        if (quote.getStatus() == QuoteStatus.AGREED) {
            return toQuoteView(quote);
        }
        if (!QuoteActionPolicy.canAgree(
            job.getStatus(), quote.getStatus(), quote.getExpiresAt(), now
        )) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        quote.agree(actor.id(), now.truncatedTo(ChronoUnit.MICROS));
        workEventRepository.save(WorkEvent.quoteAgreed(job.getId(), actor.id(), quote.getId()));
        workEventSignalService.appendWorkEventSignal(job.getRoomId(), job.getId());

        return toQuoteView(quote);
    }

    /**
     * #38 신규 제작 주문 트랜잭션에서 봇을 잠근 뒤 호출한다.
     * 작업 및 견적 잠금은 호출한 트랜잭션이 끝날 때까지 유지된다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public PayableQuote validatePayableQuote(Long quoteId) {
        Long jobId = requireJobIdByQuoteId(quoteId);
        LockedQuote locked = lockJobAndQuote(jobId, quoteId);
        ProductionJob job = locked.job();
        Quote quote = locked.quote();

        Instant now = clock.instant();
        requireCurrentUnexpiredQuote(job, quote, now);

        if (!QuoteActionPolicy.canCreatePaymentOrder(
            job.getStatus(), quote.getStatus(), quote.getExpiresAt(), now
        )) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        return new PayableQuote(quote.getId(), job.getId(), quote.getAmount(), CURRENCY);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void expire(Long quoteId) {
        Long jobId = quoteRepository.findJobIdByQuoteId(quoteId).orElse(null);
        if (jobId == null) {
            return;
        }

        LockedQuote locked = lockJobAndQuote(jobId, quoteId);
        ProductionJob job = locked.job();
        Quote quote = locked.quote();

        Instant now = clock.instant();
        if (job.getStatus() != ProductionJobStatus.QUOTED
            || !quote.getId().equals(job.getCurrentQuoteId())
            || !quote.canExpireAt(now)) {
            return;
        }

        if (productionPaymentQueryService.hasUnresolvedOrder(job.getId())) {
            return;
        }

        quote.expire(now);
        job.changeStatus(ProductionJobStatus.QUOTE_EXPIRED);
        workEventRepository.save(WorkEvent.quoteExpired(job.getId(), quote.getId()));
        workEventSignalService.appendWorkEventSignal(job.getRoomId(), job.getId());
    }

    private boolean hasInvalidOutsideQuestions(Long submissionId) {
        return testQuestionService.findForTest(submissionId)
            .stream()
            .filter(question -> question.getKind() == TestQuestionKind.OUTSIDE)
            .anyMatch(question -> question.getExpectedPages() != null
                && !question.getExpectedPages().isEmpty());
    }

    private boolean hasValidTestQuestionsForDisplay(Long submissionId) {
        List<TestQuestionView> questions =
            testQuestionService.findSubmissionQuestions(submissionId)
                .stream()
                .filter(TestQuestionView::enabled)
                .toList();

        long customerCount = questions.stream()
            .filter(question -> question.kind() == TestQuestionKind.CUSTOMER)
            .count();

        long outsideCount = questions.stream()
            .filter(question -> question.kind() == TestQuestionKind.OUTSIDE)
            .count();

        boolean customerQuestionsValid = questions.stream()
            .filter(question -> question.kind() == TestQuestionKind.CUSTOMER)
            .allMatch(question -> question.expectedPages() != null
                && !question.expectedPages().isEmpty());

        boolean outsideQuestionsValid = questions.stream()
            .filter(question -> question.kind() == TestQuestionKind.OUTSIDE)
            .allMatch(question -> question.expectedPages() == null
                || question.expectedPages().isEmpty());

        return customerCount >= 5
            && outsideCount == 2
            && customerQuestionsValid
            && outsideQuestionsValid;
    }

    private Long requireJobIdByQuoteId(Long quoteId) {
        return quoteRepository.findJobIdByQuoteId(quoteId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    private LockedQuote lockJobAndQuote(Long jobId, Long quoteId) {
        ProductionJob job = productionJobRepository.findByIdForUpdate(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        Quote quote = quoteRepository.findByIdForUpdate(quoteId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        return new LockedQuote(job, quote);
    }

    private void requireCurrentUnexpiredQuote(ProductionJob job, Quote quote, Instant now) {
        if (!quote.getId().equals(job.getCurrentQuoteId())
            || quote.getStatus() == QuoteStatus.INVALIDATED) {
            throw new BusinessException(ApplicationErrorCode.QUOTE_INVALIDATED);
        }

        if (!QuoteActionPolicy.isUnexpired(
            quote.getStatus(), quote.getExpiresAt(), now
        )) {
            throw new BusinessException(ApplicationErrorCode.QUOTE_EXPIRED);
        }
    }

    private record LockedQuote(ProductionJob job, Quote quote) {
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
