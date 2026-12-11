package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.dto.WorkEventView;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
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
        "QUOTE_REGISTERED"
    );

    private final NamedParameterJdbcTemplate jdbc;

    /**
     * 상담방에 속한 업무 카드 이력의 역할별 조회
     * 상담방 접근 권한 확인은 호출자의 책임
     */
    public CursorPage<WorkEventView> findByRoom(Long roomId, Role viewerRole, String cursor) {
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
            """, params, (result, rowNum) -> new WorkEventView(
            result.getString("id"),
            result.getString("job_id"),
            result.getString("type"),
            result.getString("from_status"),
            result.getString("to_status"),
            result.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
            result.getString("visible_actor_id"),
            result.getString("visible_reason")
        ));

        if (rows.size() <= PAGE_SIZE) {
            return CursorPage.of(rows);
        }

        List<WorkEventView> items = List.copyOf(rows.subList(0, PAGE_SIZE));
        return new CursorPage<>(items, encodeCursor(items.getLast(), roomId, viewerRole));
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
