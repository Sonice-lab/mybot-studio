package com.ragdesk.platform.statistics.service;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.statistics.dto.PendingCard;
import com.ragdesk.platform.statistics.dto.PendingCounts;
import com.ragdesk.platform.support.entity.SupportRoomType;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.ragdesk.platform.statistics.dto.PendingWorkItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.*;

// 실제 MySQL. 다른 테스트가 남긴 데이터가 있을 수 있어 "넣기 전 → 넣은 뒤" 차이로 확인
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class AdminDashboardQueryServiceTest {

    @Autowired AdminDashboardQueryService service;
    @Autowired JdbcTemplate jdbc;

    private long memberId;
    private long workspaceId;
    private long botId;
    private long roomId;

    @BeforeEach
    void setUp() {
        String unique = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES ('test', ?, ?, 'CLIENT', 'ACTIVE')",
            "dash-" + unique, "dash-" + unique + "@example.com");
        memberId = lastId();
        jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        workspaceId = lastId();
        jdbc.update("INSERT INTO bots (workspace_id, public_id, lifecycle) VALUES (?, ?, 'PROVISIONING')",
            workspaceId, "dash-" + unique);
        botId = lastId();
        jdbc.update("""
                INSERT INTO support_rooms (workspace_id, bot_id, type, status, last_activity_at)
                VALUES (?, ?, 'PRODUCTION', 'OPEN', CURRENT_TIMESTAMP(6))
                """, workspaceId, botId);
        roomId = lastId();
    }

    @AfterEach
    void tearDown() {
        // FK 역순
        jdbc.update("DELETE FROM refund_requests WHERE bot_id = ?", botId);
        jdbc.update("DELETE FROM production_jobs WHERE bot_id = ?", botId);
        jdbc.update("DELETE FROM support_rooms WHERE workspace_id = ?", workspaceId);
        jdbc.update("DELETE FROM bots WHERE id = ?", botId);
        jdbc.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
        jdbc.update("DELETE FROM members WHERE id = ?", memberId);
    }

    @Test
    void 카드별로_해당_상태만_센다() {
        PendingCounts before = service.countPending();

        insertJob("CONSULTING");
        insertJob("CONSULTING");
        insertJob("REVIEWING");
        insertJob("GENERATION_FAILED");
        insertJob("TEST_FAILED");      // 생성 실패 카드에 합산
        insertJob("INSPECTION");
        insertJob("COMPLETED");        // 대기 업무 아님
        insertJob("SUBMISSION_REQUIRED"); // 고객 차례라 운영자 대기 아님 (제안 값 기준)
        insertRefund("REQUESTED");
        insertRefund("COMPLETED");     // 끝난 환불은 안 셈

        PendingCounts after = service.countPending();

        assertThat(after.newApplication() - before.newApplication()).isEqualTo(2);
        assertThat(after.materialReview() - before.materialReview()).isEqualTo(1);
        assertThat(after.generationFailed() - before.generationFailed()).isEqualTo(2);
        assertThat(after.inspection() - before.inspection()).isEqualTo(1);
        assertThat(after.refundPending() - before.refundPending()).isEqualTo(1);
    }

    @Test
    void 대기_업무가_없어도_오류_없이_숫자를_준다() {
        PendingCounts counts = service.countPending();

        assertThat(counts.newApplication()).isNotNegative();
        assertThat(counts.refundPending()).isNotNegative();
    }

    @Test
    void 카드에_쓰는_제작_상태_이름이_제작_모듈_enum과_같다() {
        // 이수현 님이 상태 이름을 바꾸면 여기서 바로 실패 → 대시보드가 조용히 0을 세는 일 방지
        for (String status : PendingCard.statusesOf(PendingCard.Source.JOB)) {
            assertThatCode(() -> ProductionJobStatus.valueOf(status)).doesNotThrowAnyException();
        }
    }

    @Test
    void 미배정_문의는_담당자_없는_제작_상담방만_센다() {
        long before = service.countPending().unassignedInquiry();

        insertRoom("PRODUCTION", null);      // 셈
        insertRoom("PRODUCTION", memberId);  // 담당자 있음 → 안 셈
        insertRoom("GENERAL", null);         // 일반 문의는 P1 → 1차는 안 셈

        long after = service.countPending().unassignedInquiry();

        assertThat(after - before).isEqualTo(1);
    }

    @Test
    void 미배정_문의에_쓰는_상담방_유형_이름이_상담_모듈_enum과_같다() {
        assertThatCode(() -> SupportRoomType.valueOf(AdminDashboardQueryService.PRODUCTION_ROOM))
            .doesNotThrowAnyException();
    }

    @Test
    void 최근_목록은_대기_업무만_최신순으로_보여준다() {
        long oldJob = insertJobAt("REVIEWING", "2099-01-01 00:00:00");
        long newRefund = insertRefundAt("REQUESTED", "2099-01-03 00:00:00");
        insertJobAt("COMPLETED", "2099-01-04 00:00:00");       // 대기 아님 → 목록에 없음
        long newestJob = insertJobAt("TEST_FAILED", "2099-01-05 00:00:00");

        List<PendingWorkItem> items = service.recentWorkItems();

        assertThat(items).hasSizeLessThanOrEqualTo(AdminDashboardQueryService.WORK_ITEM_LIMIT);
        assertThat(items.subList(0, 3))
            .extracting(PendingWorkItem::card, PendingWorkItem::targetId)
            .containsExactly(
                tuple(PendingCard.GENERATION_FAILED, String.valueOf(newestJob)),
                tuple(PendingCard.REFUND_PENDING, String.valueOf(newRefund)),
                tuple(PendingCard.MATERIAL_REVIEW, String.valueOf(oldJob)));
        assertThat(items.get(0).createdAt()).isEqualTo(Instant.parse("2099-01-05T00:00:00Z")); // UTC 그대로
    }

    private long insertJobAt(String status, String createdAtUtc) {
        jdbc.update("INSERT INTO production_jobs (room_id, bot_id, kind, status, created_at) VALUES (?, ?, 'INITIAL', ?, ?)",
            roomId, botId, status, createdAtUtc);
        return lastId();
    }

    private long insertRefundAt(String status, String createdAtUtc) {
        jdbc.update("""
                INSERT INTO refund_requests (bot_id, kind, status, reason, request_key, created_at)
                VALUES (?, 'INITIAL', ?, 'test', ?, ?)
                """, botId, status, UUID.randomUUID().toString(), createdAtUtc);
        return lastId();
    }

    private void insertJob(String status) {
        jdbc.update("INSERT INTO production_jobs (room_id, bot_id, kind, status) VALUES (?, ?, 'INITIAL', ?)",
            roomId, botId, status);
    }

    private void insertRefund(String status) {
        jdbc.update("""
                INSERT INTO refund_requests (bot_id, kind, status, reason, request_key)
                VALUES (?, 'INITIAL', ?, 'test', ?)
                """, botId, status, UUID.randomUUID().toString());
    }

    // 제작방은 챗봇당 1개(bot_id UNIQUE)라 추가 방은 bot_id 없이 넣음. 집계는 유형·담당자만 봄
    // assigned_admin_id는 FK만 있어 테스트 회원 ID를 그대로 씀
    private void insertRoom(String type, Long assignedAdminId) {
        jdbc.update("""
                INSERT INTO support_rooms (workspace_id, type, status, assigned_admin_id, last_activity_at)
                VALUES (?, ?, 'OPEN', ?, CURRENT_TIMESTAMP(6))
                """, workspaceId, type, assignedAdminId);
    }

    private long lastId() {
        Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        return id == null ? 0 : id;
    }
}
