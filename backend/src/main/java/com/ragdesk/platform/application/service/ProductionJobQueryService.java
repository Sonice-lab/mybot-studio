package com.ragdesk.platform.application.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.application.dto.AdminJobListItem;
import com.ragdesk.platform.application.dto.JobView;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.repository.ProductionJobQueryRepository;
import com.ragdesk.platform.application.repository.ProductionJobQueryRepository.JobRow;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.*;

import com.ragdesk.platform.payment.service.ProductionPaymentQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ragdesk.platform.application.dto.JobDetail;
import com.ragdesk.platform.application.dto.JobDetail.QuoteView;
import com.ragdesk.platform.application.entity.QuoteStatus;
import com.ragdesk.platform.payment.service.ProductionPaymentQueryService.PaymentActions;
import java.time.Clock;
import java.time.Instant;


@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProductionJobQueryService {

    private static final int DEFAULT_LIMIT = 30;
    private static final int MAX_LIMIT = 100;

    private final AccountService accountService;
    private final ProductionJobQueryRepository queryRepository;
    private final SubmissionQueryService submissionQueryService;
    private final ProductionPaymentQueryService paymentQueryService;
    private final QuoteService quoteService;
    private final Clock clock;
    private final ProductionJobRepository productionJobRepository;

    public CursorPage<?> listJobs(
        LoginUser loginUser,
        ProductionJobStatus status,
        String kind,
        String cursor,
        Integer limit
    ) {
        Long workspaceId = requireQueryWorkspace(loginUser);
        boolean admin = loginUser.role() == Role.ADMIN;
        if (admin) {
            accountService.requireActiveAdmin(loginUser);
            workspaceId = null;
        } else {
            workspaceId = Objects.requireNonNull(accountService.requireWorkspace(loginUser));
        }

        int pageSize = resolvePageSize(limit);
        if (kind != null && !kind.matches("[A-Z][A-Z0-9_]{0,15}")) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        CursorPosition position = cursor == null
            ? null
            : decodeCursor(cursor, workspaceId, status, kind);

        List<JobRow> rows = queryRepository.findJobs(
            workspaceId,
            status,
            kind,
            position == null ? null : position.createdAt(),
            position == null ? null : position.id(),
            pageSize + 1
        );

        boolean hasNextPage = rows.size() > pageSize;
        List<JobRow> pageRows = hasNextPage ? rows.subList(0, pageSize) : rows;
        String nextCursor = hasNextPage
            ? encodeCursor(pageRows.getLast(), workspaceId, status, kind)
            : null;

        if (admin) {
            Map<Long, String> names = accountService.findWorkspaceOwnerNames(
                pageRows.stream().map(JobRow::workspaceId).distinct().toList()
            );
            List<AdminJobListItem> items = pageRows.stream()
                .map(row -> new AdminJobListItem(
                    toJobView(row), names.get(row.workspaceId()), row.siteName()
                ))
                .toList();
            return new CursorPage<>(items, nextCursor);
        }

        return new CursorPage<>(
            pageRows.stream().map(this::toJobView).toList(), nextCursor
        );
    }

    public JobDetail getJob(LoginUser loginUser, Long jobId) {
        Long workspaceId = requireQueryWorkspace(loginUser);
        JobRow row = queryRepository.findJob(jobId, workspaceId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        JobView job = toJobView(row);
        var submission = submissionQueryService
            .findCurrentSubmission(row.id(), row.currentSubmissionId())
            .orElse(null);
        var quote = queryRepository.findCurrentQuote(row.id(), row.currentQuoteId())
            .orElse(null);
        var pendingOrder = paymentQueryService.findPendingOrderForJob(
            row.id(), row.botId(), row.currentQuoteId()
        ).orElse(null);

        List<String> allowedActions = resolveAllowedActions(loginUser, row, quote);

        if (loginUser.role() == Role.ADMIN) {
            var payment = paymentQueryService.findPaymentSummary(row.paidPaymentId())
                .orElse(null);
            return new JobDetail.Admin(
                job, submission, quote, pendingOrder, payment, allowedActions
            );
        }

        return new JobDetail.Customer(job, submission, quote, pendingOrder, allowedActions);
    }

    // #70 탈퇴 조건 확인용 (계약: 이수현). 끝나지 않은 제작 업무 ID, ID 오름차순. 없으면 빈 목록
    // 제외 상태: COMPLETED·CANCELED·IMPOSSIBLE·REFUNDED·QUOTE_EXPIRED
    public List<Long> findOpenJobIds(Long workspaceId) {
        return productionJobRepository.findOpenJobIds(workspaceId);
    }

    private List<String> resolveAllowedActions(
        LoginUser loginUser,
        JobRow row,
        QuoteView quote
    ) {
        List<String> actions = new ArrayList<>();

        if (loginUser.role() == Role.ADMIN) {
            // 미배정 작업은 최초 처리가 가능하다. 실제 배정은 변경 API에서 수행한다.
            if (row.assignedAdminId() != null
                && !row.assignedAdminId().equals(loginUser.id())) {
                return List.of();
            }

            if (JobTransitionPolicy.canRequestSubmission(row.status())) {
                actions.add("REQUEST_SUBMISSION");
            }

            if (JobTransitionPolicy.canRequestRevision(row.status())
                && row.currentSubmissionId() != null) {
                actions.add("REQUEST_REVISION");
            }

            if (quoteService.canRegisterQuoteForDisplay(
                row.id(),
                row.status(),
                row.currentSubmissionId(),
                row.currentQuoteId()
            )) {
                actions.add("REGISTER_QUOTE");
            }

            // #80 제작 불가 판정: 결제 후 완료 전 작업. 서비스가 같은 규칙으로 다시 검사함
            if (row.paidPaymentId() != null
                && JobTransitionPolicy.canJudgeImpossible(row.status())) {
                actions.add("MARK_IMPOSSIBLE");
            }

            // #80 판정 철회: 작업이 IMPOSSIBLE인 동안은 PG 시작 전이다 (PG를 시작하면 같은 트랜잭션에서 REFUNDING으로 바뀜).
            // 자동 등록된 환불 요청이 아직 요청됨·승인됨일 때만 (BR-REF-06)
            if (JobTransitionPolicy.canWithdrawImpossible(row.status())
                && row.refundAutoCreated()
                && ("REQUESTED".equals(row.refundStatus()) || "APPROVED".equals(row.refundStatus()))) {
                actions.add("WITHDRAW_IMPOSSIBLE");
            }

            return List.copyOf(actions);
        }

        // 고객의 작업 소유권은 상세 조회 범위에서 이미 확인했다.
        if (JobTransitionPolicy.canSubmit(row.status())) {
            actions.add("SUBMIT_MATERIALS");
        }

        if (JobTransitionPolicy.canCancel(row.status(), row.paidPaymentId())
            && !paymentQueryService.hasUnresolvedOrderForDisplay(row.id())) {
            actions.add("CANCEL_JOB");
        }

        PaymentActions paymentActions = paymentQueryService.resolvePaymentActions(
            row.id(), row.botId(), row.currentQuoteId()
        );

        if (quote != null) {
            QuoteStatus quoteStatus = QuoteStatus.valueOf(quote.status());
            Instant now = clock.instant();

            if (QuoteActionPolicy.canAgree(
                row.status(), quoteStatus, quote.expiresAt(), now
            )) {
                actions.add("AGREE_QUOTE");
            }

            if (QuoteActionPolicy.canCreatePaymentOrder(
                row.status(), quoteStatus, quote.expiresAt(), now
            ) && paymentActions.canCreateOrder()) {
                actions.add("CREATE_PAYMENT_ORDER");
            }
        }

        if (paymentActions.canContinuePayment()) {
            actions.add("CONTINUE_PAYMENT");
        }

        if (paymentActions.canCheckPaymentResult()) {
            actions.add("CHECK_PAYMENT_RESULT");
        }

        return List.copyOf(actions);
    }

    private Long requireQueryWorkspace(LoginUser loginUser) {
        if (loginUser == null) {
            throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
        }
        if (loginUser.role() == Role.ADMIN) {
            accountService.requireActiveAdmin(loginUser);
            return null;
        }
        return Objects.requireNonNull(accountService.requireWorkspace(loginUser));
    }

    private int resolvePageSize(Integer limit) {
        if (limit == null) {
            return DEFAULT_LIMIT;
        }
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
        return limit;
    }

    private JobView toJobView(JobRow row) {
        return new JobView(
            row.id().toString(),
            row.kind(),
            row.botId().toString(),
            row.roomId().toString(),
            row.status(),
            resolveDisplayStatus(row),
            Objects.toString(row.assignedAdminId(), null),
            row.createdAt().toInstant(ZoneOffset.UTC),
            row.updatedAt().toInstant(ZoneOffset.UTC)
        );
    }

    private String resolveDisplayStatus(JobRow row) {
        ProductionJobStatus status = row.status();

        if (status == ProductionJobStatus.REFUNDED) {
            return baseDisplayStatus(status);
        }

        String refundDisplay = resolveRefundDisplayStatus(row);
        if (refundDisplay != null) {
            return refundDisplay;
        }

        if (status == ProductionJobStatus.QUOTED
            || status == ProductionJobStatus.QUOTE_EXPIRED) {
            if (row.paymentConfirmationPending()) {
                return "결제 확인 중";
            }
            if (status == ProductionJobStatus.QUOTE_EXPIRED
                || "EXPIRED".equals(row.quoteStatus())
                || row.quoteExpiredByTime()) {
                return "견적 만료";
            }
            if ("AGREED".equals(row.quoteStatus())) {
                return "결제 대기";
            }
        }

        return baseDisplayStatus(status);
    }

    private String resolveRefundDisplayStatus(JobRow row) {
        if (row.refundStatus() == null) {
            return null;
        }

        return switch (row.refundStatus()) {
            case "REQUESTED", "APPROVED", "PROCESSING", "UNKNOWN", "PARTIAL" ->
                "환불 처리 중";
            case "FAILED" ->
                row.refundAutoCreated() ? "환불 처리 중" : "환불 검토 필요";
            case "REJECTED" ->
                row.refundAutoCreated() ? null : "환불 검토 필요";
            default -> null;
        };
    }

    private String baseDisplayStatus(ProductionJobStatus status) {
        return switch (status) {
            case CONSULTING -> "상담 중";
            case SUBMISSION_REQUIRED -> "자료 제출 필요";
            case REVIEWING, PAID_REVISION_REVIEW -> "자료 검토 중";
            case REVISION_REQUIRED -> "자료 보완 필요";
            case QUOTED -> "견적 확인 필요";
            case QUOTE_EXPIRED -> "견적 만료";
            case PAID, GENERATING -> "챗봇 생성 중";
            case TESTING, TEST_FAILED, INSPECTION -> "검수 중";
            case GENERATION_FAILED -> "제작 지연";
            case COMPLETED -> "제작 완료";
            case CANCELED -> "신청 취소";
            case IMPOSSIBLE, REFUNDING -> "환불 처리 중";
            case REFUNDED -> "환불 완료";
        };
    }

    private String encodeCursor(
        JobRow lastRow,
        Long workspaceId,
        ProductionJobStatus status,
        String kind
    ) {
        String value = cursorScope(workspaceId, status, kind)
            + "|" + lastRow.createdAt()
            + "|" + lastRow.id();

        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private CursorPosition decodeCursor(
        String cursor,
        Long workspaceId,
        ProductionJobStatus status,
        String kind
    ) {
        try {
            String value = new String(
                Base64.getUrlDecoder().decode(cursor),
                StandardCharsets.UTF_8
            );
            String[] parts = value.split("\\|", -1);
            if (parts.length != 5
                || !cursorScope(workspaceId, status, kind)
                .equals(String.join("|", parts[0], parts[1], parts[2]))) {
                throw new IllegalArgumentException("커서 조회 범위 불일치");
            }

            LocalDateTime createdAt = LocalDateTime.parse(parts[3]);
            long id = Long.parseLong(parts[4]);
            if (id <= 0) {
                throw new IllegalArgumentException("커서 작업 ID는 양수여야 함");
            }

            return new CursorPosition(createdAt, id);
        } catch (IllegalArgumentException | DateTimeParseException exception) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
    }

    private String cursorScope(
        Long workspaceId,
        ProductionJobStatus status,
        String kind
    ) {
        return Objects.toString(workspaceId, "ADMIN")
            + "|" + Objects.toString(status, "")
            + "|" + Objects.toString(kind, "");
    }

    private record CursorPosition(LocalDateTime createdAt, long id) {
    }
}
