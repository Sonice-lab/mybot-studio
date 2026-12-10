package com.ragdesk.platform.statistics.service;

import com.ragdesk.platform.statistics.dto.PendingCounts;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

// 운영자 대기 업무 집계 (#32, API-09-06)
// 통계 조회 예외(상세설계 13장): 다른 모듈 표를 읽기 전용 SQL로만 읽음. 엔티티·저장소는 쓰지 않음
// 상태 이름은 문자열 상수. 제작 모듈 enum과 어긋나지 않는지는 테스트에서 ProductionJobStatus와 대조
@Service
public class AdminDashboardQueryService {

    // 카드 ↔ production_jobs.status (이수현 님 확인 전 제안 값, #32 댓글)
    static final List<String> NEW_APPLICATION = List.of("CONSULTING");
    static final List<String> MATERIAL_REVIEW = List.of("REVIEWING");
    static final List<String> GENERATION_FAILED = List.of("GENERATION_FAILED", "TEST_FAILED");
    static final List<String> INSPECTION = List.of("INSPECTION");
    static final List<String> ALL_JOB_STATUSES = Stream.of(NEW_APPLICATION, MATERIAL_REVIEW, GENERATION_FAILED, INSPECTION)
        .flatMap(List::stream)
        .toList();

    // refund_requests.status (#31에서 enum으로 만들 예정)
    static final String REFUND_REQUESTED = "REQUESTED";

    private final NamedParameterJdbcTemplate jdbc;

    public AdminDashboardQueryService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // 데이터가 없으면 모두 0
    @Transactional(readOnly = true)
    public PendingCounts countPending() {
        // 인덱스 (status, created_at)의 앞 컬럼으로 한 번에 상태별 개수
        Map<String, Long> byStatus = new HashMap<>();
        jdbc.query("""
                SELECT status, COUNT(*) AS cnt
                FROM production_jobs
                WHERE status IN (:statuses)
                GROUP BY status
                """,
            Map.of("statuses", ALL_JOB_STATUSES),
            (RowCallbackHandler) rs -> byStatus.put(rs.getString("status"), rs.getLong("cnt")));

        Long refundPending = jdbc.queryForObject(
            "SELECT COUNT(*) FROM refund_requests WHERE status = :status",
            Map.of("status", REFUND_REQUESTED),
            Long.class);

        return new PendingCounts(
            sum(byStatus, NEW_APPLICATION),
            sum(byStatus, MATERIAL_REVIEW),
            sum(byStatus, GENERATION_FAILED),
            sum(byStatus, INSPECTION),
            refundPending == null ? 0 : refundPending);
    }

    private static long sum(Map<String, Long> byStatus, List<String> statuses) {
        return statuses.stream().mapToLong(s -> byStatus.getOrDefault(s, 0L)).sum();
    }
}
