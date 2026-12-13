package com.ragdesk.platform.application.repository;

import com.ragdesk.platform.application.entity.ProductionJobStatus;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import com.ragdesk.platform.application.dto.JobDetail.QuoteView;
import java.time.ZoneOffset;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class ProductionJobQueryRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public List<JobRow> findJobs(
        Long workspaceId,
        ProductionJobStatus status,
        String kind,
        LocalDateTime cursorCreatedAt,
        Long cursorId,
        int fetchSize
    ) {
        return queryJobs(
            null, workspaceId, status, kind, cursorCreatedAt, cursorId, fetchSize
        );
    }

    public Optional<JobRow> findJob(Long jobId, Long workspaceId) {
        return queryJobs(jobId, workspaceId, null, null, null, null, 1)
            .stream()
            .findFirst();
    }

    private List<JobRow> queryJobs(
        Long jobId,
        Long workspaceId,
        ProductionJobStatus status,
        String kind,
        LocalDateTime cursorCreatedAt,
        Long cursorId,
        int fetchSize
    ) {
        var params = new MapSqlParameterSource()
            .addValue("jobId", jobId, Types.BIGINT)
            .addValue("workspaceId", workspaceId, Types.BIGINT)
            .addValue("status", status == null ? null : status.name(), Types.VARCHAR)
            .addValue("kind", kind, Types.VARCHAR)
            .addValue("cursorCreatedAt", cursorCreatedAt, Types.TIMESTAMP)
            .addValue("cursorId", cursorId, Types.BIGINT)
            .addValue("fetchSize", fetchSize);

        return jdbc.query("""
            SELECT job.id, job.kind, job.bot_id, job.room_id, job.status,
                   room.workspace_id, submission.site_name,
                   job.current_submission_id, job.current_quote_id, job.paid_payment_id,
                   room.assigned_admin_id, job.created_at, job.updated_at,
                   quote.status AS quote_status,
                   COALESCE(quote.expires_at <= UTC_TIMESTAMP(6), FALSE)
                       AS quote_expired_by_time,
                   EXISTS (
                       SELECT 1
                       FROM payment_orders payment_order
                       WHERE payment_order.quote_id = job.current_quote_id
                         AND payment_order.status IN ('PENDING', 'UNKNOWN')
                   ) AS payment_confirmation_pending,
                   refund.status AS refund_status,
                   refund.auto_created AS refund_auto_created
            FROM production_jobs job
            JOIN support_rooms room ON room.id = job.room_id
            LEFT JOIN submissions submission ON submission.id = job.current_submission_id
            LEFT JOIN quotes quote ON quote.id = job.current_quote_id
            LEFT JOIN refund_requests refund ON refund.id = (
                SELECT request.id
                FROM refund_requests request
                WHERE request.job_id = job.id
                  AND request.kind <> 'LATE_PAYMENT'
                ORDER BY request.created_at DESC, request.id DESC
                LIMIT 1
            )
            WHERE (:jobId IS NULL OR job.id = :jobId)
              AND (:workspaceId IS NULL OR room.workspace_id = :workspaceId)
              AND (:status IS NULL OR job.status = :status)
              AND (:kind IS NULL OR job.kind = :kind)
              AND (
                  :cursorCreatedAt IS NULL
                  OR job.created_at < :cursorCreatedAt
                  OR (job.created_at = :cursorCreatedAt AND job.id < :cursorId)
              )
            ORDER BY job.created_at DESC, job.id DESC
            LIMIT :fetchSize
            """, params, (row, rowNum) -> new JobRow(
            row.getLong("id"),
            row.getString("kind"),
            row.getLong("bot_id"),
            row.getLong("room_id"),
            ProductionJobStatus.valueOf(row.getString("status")),
            row.getObject("assigned_admin_id", Long.class),
            row.getObject("created_at", LocalDateTime.class),
            row.getObject("updated_at", LocalDateTime.class),
            row.getString("quote_status"),
            row.getBoolean("quote_expired_by_time"),
            row.getBoolean("payment_confirmation_pending"),
            row.getString("refund_status"),
            row.getBoolean("refund_auto_created"),
            row.getLong("workspace_id"),
            row.getString("site_name"),
            row.getObject("current_submission_id", Long.class),
            row.getObject("current_quote_id", Long.class),
            row.getObject("paid_payment_id", Long.class)
        ));
    }

    public Optional<QuoteView> findCurrentQuote(Long jobId, Long quoteId) {
        if (quoteId == null) {
            return Optional.empty();
        }

        var params = new MapSqlParameterSource()
            .addValue("jobId", jobId)
            .addValue("quoteId", quoteId);

        return jdbc.query("""
            SELECT id, job_id, submission_id, amount, reason, status,
                   expires_at, agreed_at
            FROM quotes
            WHERE id = :quoteId AND job_id = :jobId
            """, params, (row, rowNum) -> {
                LocalDateTime agreedAt = row.getObject("agreed_at", LocalDateTime.class);

                return new QuoteView(
                    row.getString("id"),
                    row.getString("job_id"),
                    row.getString("submission_id"),
                    row.getLong("amount"),
                    "KRW",
                    row.getString("reason"),
                    row.getString("status"),
                    row.getObject("expires_at", LocalDateTime.class)
                        .toInstant(ZoneOffset.UTC),
                    agreedAt == null ? null : agreedAt.toInstant(ZoneOffset.UTC)
                );
            })
            .stream()
            .findFirst();
    }

    public record JobRow(
        Long id,
        String kind,
        Long botId,
        Long roomId,
        ProductionJobStatus status,
        Long assignedAdminId,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        String quoteStatus,
        boolean quoteExpiredByTime,
        boolean paymentConfirmationPending,
        String refundStatus,
        boolean refundAutoCreated,
        Long workspaceId,
        String siteName,
        Long currentSubmissionId,
        Long currentQuoteId,
        Long paidPaymentId
    ) {
    }
}
