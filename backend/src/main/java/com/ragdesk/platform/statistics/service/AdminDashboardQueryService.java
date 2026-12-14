package com.ragdesk.platform.statistics.service;

import com.ragdesk.platform.statistics.dto.PendingCard;
import com.ragdesk.platform.statistics.dto.PendingCard.Source;
import com.ragdesk.platform.statistics.dto.PendingCounts;
import com.ragdesk.platform.statistics.dto.PendingDashboardView;
import com.ragdesk.platform.statistics.dto.PendingWorkItem;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// 운영자 대기 업무 집계 (#32, API-09-06)
// 통계 조회 예외(상세설계 13장): 다른 모듈 표를 읽기 전용 SQL로만 읽음. 엔티티·저장소는 쓰지 않음
@Service
public class AdminDashboardQueryService {

    static final int WORK_ITEM_LIMIT = 20;
    // 미배정 문의 1차 범위: 제작 상담방만 (일반 문의는 P1). 제작방은 닫히지 않아 상태 조건 없음 (#32 댓글 합의)
    static final String PRODUCTION_ROOM = "PRODUCTION";

    private final NamedParameterJdbcTemplate jdbc;

    public AdminDashboardQueryService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // 개수와 최근 목록을 같은 시점으로 (읽기 전용 트랜잭션 = 같은 스냅샷)
    @Transactional(readOnly = true)
    public PendingDashboardView getPending() {
        return new PendingDashboardView(countPending(), recentWorkItems());
    }

    // 데이터가 없으면 모두 0
    @Transactional(readOnly = true)
    public PendingCounts countPending() {
        // 인덱스 (status, created_at)의 앞 컬럼으로 한 번에 상태별 개수
        Map<String, Long> jobsByStatus = new HashMap<>();
        jdbc.query("""
                SELECT status, COUNT(*) AS cnt
                FROM production_jobs
                WHERE status IN (:statuses)
                GROUP BY status
                """,
            Map.of("statuses", PendingCard.statusesOf(Source.JOB)),
            (RowCallbackHandler) rs -> jobsByStatus.put(rs.getString("status"), rs.getLong("cnt")));

        Long refundPending = jdbc.queryForObject(
            "SELECT COUNT(*) FROM refund_requests WHERE status IN (:statuses)",
            Map.of("statuses", PendingCard.statusesOf(Source.REFUND)),
            Long.class);

        // 담당자 없는 방. 인덱스 (assigned_admin_id, status)의 앞 컬럼 사용
        Long unassignedInquiry = jdbc.queryForObject(
            "SELECT COUNT(*) FROM support_rooms WHERE type = :type AND assigned_admin_id IS NULL",
            Map.of("type", PRODUCTION_ROOM),
            Long.class);

        return new PendingCounts(
            sum(jobsByStatus, PendingCard.NEW_APPLICATION),
            sum(jobsByStatus, PendingCard.MATERIAL_REVIEW),
            sum(jobsByStatus, PendingCard.GENERATION_FAILED),
            sum(jobsByStatus, PendingCard.INSPECTION),
            refundPending == null ? 0 : refundPending,
            unassignedInquiry == null ? 0 : unassignedInquiry);
    }

    // 제작·환불 대기 중 최신 20건. 각 쪽에서 먼저 20건으로 줄인 뒤 합쳐 다시 20건
    List<PendingWorkItem> recentWorkItems() {
        return jdbc.query("""
                (SELECT 'JOB' AS source, id, status, created_at
                   FROM production_jobs WHERE status IN (:jobStatuses)
                   ORDER BY created_at DESC, id DESC LIMIT :limit)
                UNION ALL
                (SELECT 'REFUND' AS source, id, status, created_at
                   FROM refund_requests WHERE status IN (:refundStatuses)
                   ORDER BY created_at DESC, id DESC LIMIT :limit)
                ORDER BY created_at DESC, id DESC
                LIMIT :limit
                """,
            Map.of(
                "jobStatuses", PendingCard.statusesOf(Source.JOB),
                "refundStatuses", PendingCard.statusesOf(Source.REFUND),
                "limit", WORK_ITEM_LIMIT),
            (rs, rowNum) -> {
                Source source = Source.valueOf(rs.getString("source"));
                String status = rs.getString("status");
                PendingCard card = PendingCard.of(source, status).orElseThrow(); // IN 조건이라 항상 있음
                LocalDateTime createdAt = rs.getObject("created_at", LocalDateTime.class);
                return new PendingWorkItem(card, String.valueOf(rs.getLong("id")), status,
                    createdAt.toInstant(ZoneOffset.UTC)); // DB는 UTC 저장
            });
    }

    private static long sum(Map<String, Long> byStatus, PendingCard card) {
        return card.statuses().stream().mapToLong(s -> byStatus.getOrDefault(s, 0L)).sum();
    }
}
