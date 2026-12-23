package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.dto.WorkEventView;
import com.ragdesk.platform.application.repository.QuoteRepository;
import com.ragdesk.platform.application.repository.SubmissionRepository;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.payment.service.ProductionPaymentQueryService;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WorkEventQueryService {

    private static final int PAGE_SIZE = 30;
    private static final String REVISION_REQUESTED = "REVISION_REQUESTED";
    private static final List<String> CARD_EVENT_TYPES = List.of(
        "SUBMISSION_REQUESTED",
        "SUBMISSION_RECEIVED",
        REVISION_REQUESTED,
        "JOB_CANCELED",
        "JOB_IMPOSSIBLE",
        "JOB_IMPOSSIBLE_WITHDRAWN",
        "QUOTE_REGISTERED",
        "QUOTE_AGREED",
        "QUOTE_EXPIRED",
        "PAYMENT_CONFIRMED"
    );

    private final NamedParameterJdbcTemplate jdbc;
    private final SubmissionRepository submissionRepository;
    private final QuoteRepository quoteRepository;
    private final ProductionPaymentQueryService productionPaymentQueryService;

    /**
     * 상담방에 속한 업무 카드 이력의 역할별 조회
     * 상담방 접근 권한 확인은 호출자의 책임
     */
    @Transactional(readOnly = true)
    public CursorPage<WorkEventView> findByRoom(
        Long roomId, Role viewerRole, String cursor
    ) {
        boolean admin = viewerRole == Role.ADMIN;
        var params = new MapSqlParameterSource()
            .addValue("roomId", roomId)
            .addValue("admin", admin)
            .addValue("eventTypes", CARD_EVENT_TYPES)
            .addValue("revisionRequested", REVISION_REQUESTED)
            .addValue("limit", PAGE_SIZE + 1);

        String cursorCondition = "";
        if (cursor != null) {
            WorkEventCursor position = decodeCursor(cursor, roomId, viewerRole);
            params.addValue(
                "cursorCreatedAt", LocalDateTime.ofInstant(position.createdAt(), ZoneOffset.UTC)
            );
            params.addValue("cursorId", position.id());

            cursorCondition = """
                  AND (
                      event.created_at < :cursorCreatedAt
                      OR (event.created_at = :cursorCreatedAt AND event.id < :cursorId)
                  )
                """;
        }

        List<WorkEventView> rows = jdbc.query("""
            SELECT event.id, event.job_id, event.type, event.from_status, event.to_status,
                   event.created_at,
                   event.event_key,
                   CASE event.type
                       WHEN 'SUBMISSION_RECEIVED'
                           THEN JSON_UNQUOTE(JSON_EXTRACT(event.detail, '$.submissionId'))
                       WHEN 'REVISION_REQUESTED'
                           THEN JSON_UNQUOTE(JSON_EXTRACT(event.detail, '$.submissionId'))
                       WHEN 'QUOTE_REGISTERED'
                           THEN JSON_UNQUOTE(JSON_EXTRACT(event.detail, '$.quoteId'))
                       WHEN 'QUOTE_AGREED'
                           THEN JSON_UNQUOTE(JSON_EXTRACT(event.detail, '$.quoteId'))
                       WHEN 'QUOTE_EXPIRED'
                           THEN JSON_UNQUOTE(JSON_EXTRACT(event.detail, '$.quoteId'))
                       WHEN 'PAYMENT_CONFIRMED'
                           THEN JSON_UNQUOTE(JSON_EXTRACT(event.detail, '$.paymentId'))
                   END AS detail_target_id,
                   CASE WHEN :admin THEN event.actor_id END AS visible_actor_id,
                   CASE WHEN :admin OR event.type = :revisionRequested
                        THEN event.reason END AS visible_reason
            FROM work_events event
            JOIN production_jobs job ON job.id = event.job_id
            WHERE job.room_id = :roomId
              AND event.type IN (:eventTypes)
            """ + cursorCondition + """
            ORDER BY event.created_at DESC, event.id DESC
            LIMIT :limit
            """, params, (result, rowNum) -> {
            String type = result.getString("type");
            Long jobId = result.getLong("job_id");

            String targetId = resolveTargetId(
                type,
                jobId,
                result.getString("event_key"),
                result.getString("detail_target_id")
            );

            return new WorkEventView(
                result.getString("id"),
                result.getString("job_id"),
                type,
                result.getString("from_status"),
                result.getString("to_status"),
                result.getObject("created_at", LocalDateTime.class)
                    .toInstant(ZoneOffset.UTC),
                result.getString("visible_actor_id"),
                result.getString("visible_reason"),
                isSubmissionEvent(type) ? targetId : null,
                isQuoteEvent(type) ? targetId : null,
                "PAYMENT_CONFIRMED".equals(type) ? targetId : null
            );
        });

        if (rows.size() <= PAGE_SIZE) {
            return CursorPage.of(rows);
        }

        List<WorkEventView> items = List.copyOf(rows.subList(0, PAGE_SIZE));
        return new CursorPage<>(items, encodeCursor(items.getLast(), roomId, viewerRole));
    }

    private String resolveTargetId(
        String type,
        Long jobId,
        String eventKey,
        String detailTargetId
    ) {
        String targetType = switch (type) {
            case "SUBMISSION_RECEIVED", "REVISION_REQUESTED" -> "submission";
            case "QUOTE_REGISTERED", "QUOTE_AGREED", "QUOTE_EXPIRED" -> "quote";
            case "PAYMENT_CONFIRMED" -> "payment";
            default -> null;
        };

        if (targetType == null) {
            return null;
        }

        String prefix = type + ":" + targetType + ":";
        if (eventKey == null || !eventKey.startsWith(prefix)) {
            return null;
        }

        Long targetId = parseTargetId(eventKey.substring(prefix.length()));
        if (targetId == null) {
            return null;
        }

        if (detailTargetId != null
            && !targetId.equals(parseTargetId(detailTargetId))) {
            return null;
        }

        boolean belongsToJob = switch (targetType) {
            case "submission" ->
                submissionRepository.existsByIdAndJobId(targetId, jobId);
            case "quote" ->
                quoteRepository.existsByIdAndJobId(targetId, jobId);
            case "payment" ->
                productionPaymentQueryService.belongsToJob(targetId, jobId);
            default -> false;
        };

        return belongsToJob ? targetId.toString() : null;
    }

    private Long parseTargetId(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        try {
            long id = Long.parseLong(value);
            return id > 0 ? id : null;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private boolean isSubmissionEvent(String type) {
        return "SUBMISSION_RECEIVED".equals(type)
            || "REVISION_REQUESTED".equals(type);
    }

    private boolean isQuoteEvent(String type) {
        return "QUOTE_REGISTERED".equals(type)
            || "QUOTE_AGREED".equals(type)
            || "QUOTE_EXPIRED".equals(type);
    }

    private String encodeCursor(WorkEventView lastEvent, Long roomId, Role viewerRole) {
        String value = lastEvent.createdAt() + "|" + lastEvent.id() + "|" + roomId + "|" + viewerRole;
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private WorkEventCursor decodeCursor(String cursor, Long roomId, Role viewerRole) {
        try {
            String value = new String(
                Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8
            );
            String[] parts = value.split("\\|", -1);
            if (parts.length != 4
                || !roomId.toString().equals(parts[2])
                || !viewerRole.name().equals(parts[3])) {
                throw new IllegalArgumentException("Invalid work event cursor scope");
            }

            long id = Long.parseLong(parts[1]);
            if (id < 1) {
                throw new IllegalArgumentException("Invalid work event cursor ID");
            }

            return new WorkEventCursor(Instant.parse(parts[0]), id);
        } catch (IllegalArgumentException | DateTimeParseException exception) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
    }

    private record WorkEventCursor(Instant createdAt, long id) {}
}
