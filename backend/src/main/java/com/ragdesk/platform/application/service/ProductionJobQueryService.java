package com.ragdesk.platform.application.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.application.dto.JobView;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.repository.ProductionJobQueryRepository;
import com.ragdesk.platform.application.repository.ProductionJobQueryRepository.CustomerJobRow;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProductionJobQueryService {

    private static final int DEFAULT_LIMIT = 30;
    private static final int MAX_LIMIT = 100;

    private final AccountService accountService;
    private final ProductionJobQueryRepository queryRepository;

    public CursorPage<JobView> listCustomerJobs(
        LoginUser loginUser,
        ProductionJobStatus status,
        String kind,
        String cursor,
        Integer limit
    ) {
        Long workspaceId = accountService.requireWorkspace(loginUser);
        int pageSize = resolvePageSize(limit);

        if (kind != null && !kind.matches("[A-Z][A-Z0-9_]{0,15}")) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        CursorPosition position = cursor == null
            ? null
            : decodeCursor(cursor, workspaceId, status, kind);

        List<CustomerJobRow> rows = queryRepository.findCustomerJobs(
            workspaceId,
            status,
            kind,
            position == null ? null : position.createdAt(),
            position == null ? null : position.id(),
            pageSize + 1
        );

        if (rows.size() <= pageSize) {
            return CursorPage.of(rows.stream().map(this::toJobView).toList());
        }

        List<CustomerJobRow> pageRows = rows.subList(0, pageSize);
        List<JobView> items = pageRows.stream().map(this::toJobView).toList();
        String nextCursor = encodeCursor(pageRows.getLast(), workspaceId, status, kind);

        return new CursorPage<>(items, nextCursor);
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

    private JobView toJobView(CustomerJobRow row) {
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

    private String resolveDisplayStatus(CustomerJobRow row) {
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
                || "EXPIRED".equals(row.quoteStatus())) {
                return "견적 만료";
            }
            if ("AGREED".equals(row.quoteStatus())) {
                return "결제 대기";
            }
        }

        return baseDisplayStatus(status);
    }

    private String resolveRefundDisplayStatus(CustomerJobRow row) {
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
        CustomerJobRow lastRow,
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
        return workspaceId + "|" + Objects.toString(status, "")
            + "|" + Objects.toString(kind, "");
    }

    private record CursorPosition(LocalDateTime createdAt, long id) {
    }
}
