package com.ragdesk.platform.application.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.Role;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ProductionJobSubmissionRequestControllerTest {

    private static final String URL =
        "/api/v1/production-jobs/{jobId}/submission-request";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transaction;
    private Long customerId;
    private Long adminId;
    private Long otherAdminId;
    private Long workspaceId;
    private Long botId;
    private Long roomId;
    private Long jobId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {
            customerId = insertMember(Role.CLIENT);
            adminId = insertMember(Role.ADMIN);
            otherAdminId = insertMember(Role.ADMIN);

            jdbcTemplate.update(
                "INSERT INTO workspaces (member_id) VALUES (?)", customerId);
            workspaceId = lastInsertedId();
            botId = chatbotService.createCandidateBot(workspaceId);

            jdbcTemplate.update("""
                INSERT INTO support_rooms (
                    workspace_id, bot_id, type, status, last_activity_at
                )
                VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))
                """, workspaceId, botId);
            roomId = lastInsertedId();

            jdbcTemplate.update("""
                INSERT INTO production_jobs (room_id, bot_id, kind, status, open_slot)
                VALUES (?, ?, 'INITIAL', 'CONSULTING', 1)
                """, roomId, botId);
            jobId = lastInsertedId();
        });
    }

    @AfterEach
    void cleanUp() {
        transaction.executeWithoutResult(status -> {
            jdbcTemplate.update("""
                DELETE FROM notifications
                WHERE target_type = 'PRODUCTION_JOB' AND target_id = ?
                """, jobId);
            jdbcTemplate.update("DELETE FROM work_events WHERE job_id = ?", jobId);
            jdbcTemplate.update("DELETE FROM support_assignments WHERE room_id = ?", roomId);
            jdbcTemplate.update("DELETE FROM production_jobs WHERE id = ?", jobId);
            jdbcTemplate.update("DELETE FROM support_rooms WHERE id = ?", roomId);
            jdbcTemplate.update("DELETE FROM bots WHERE id = ?", botId);
            jdbcTemplate.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
            jdbcTemplate.update(
                "DELETE FROM members WHERE id IN (?, ?, ?)",
                customerId, adminId, otherAdminId);
        });
    }

    @Test
    void 미배정_작업에_제출을_요청하면_담당자와_상태가_변경되고_고객에게_알림이_저장된다()
        throws Exception {

        mockMvc.perform(requestAs(adminId, Role.ADMIN))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.id").value(jobId.toString()))
            .andExpect(jsonPath("$.data.roomId").value(roomId.toString()))
            .andExpect(jsonPath("$.data.status").value("SUBMISSION_REQUIRED"))
            .andExpect(jsonPath("$.data.displayStatus").value("자료 제출 필요"))
            .andExpect(jsonPath("$.data.assignedAdminId").value(adminId.toString()));

        assertJobAndRoom("SUBMISSION_REQUIRED", adminId);
        assertSingleSubmissionRequestStored();
    }

    @Test
    void 비담당_운영자는_제출을_요청할_수_없다() throws Exception {
        transaction.executeWithoutResult(status -> {
            jdbcTemplate.update("""
                UPDATE support_rooms
                SET assigned_admin_id = ?
                WHERE id = ?
                """, otherAdminId, roomId);

            jdbcTemplate.update("""
                INSERT INTO support_assignments (room_id, to_admin_id, actor_id)
                VALUES (?, ?, ?)
                """, roomId, otherAdminId, otherAdminId);
        });

        mockMvc.perform(requestAs(adminId, Role.ADMIN))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("ROOM_ASSIGNED_TO_OTHER"));

        assertJobAndRoom("CONSULTING", otherAdminId);
        assertThat(assignedAdminHistory()).containsExactly(otherAdminId);
        assertNoSubmissionRequestStored();
    }

    @Test
    void 담당_운영자가_다시_요청하면_INVALID_STATE를_반환한다() throws Exception {
        mockMvc.perform(requestAs(adminId, Role.ADMIN))
            .andExpect(status().isOk());

        mockMvc.perform(requestAs(adminId, Role.ADMIN))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        assertJobAndRoom("SUBMISSION_REQUIRED", adminId);
        assertSingleSubmissionRequestStored();
    }

    @Test
    void 고객은_자신의_작업에도_제출을_요청할_수_없다() throws Exception {
        mockMvc.perform(requestAs(customerId, Role.CLIENT))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        assertJobAndRoom("CONSULTING", null);
        assertThat(assignedAdminHistory()).isEmpty();
        assertNoSubmissionRequestStored();
    }

    private MockHttpServletRequestBuilder requestAs(Long userId, Role role) {
        return post(URL, jobId)
            .with(csrf())
            .header("X-Dev-User-Id", userId.toString())
            .header("X-Dev-Role", role.name())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{}");
    }

    private void assertJobAndRoom(String expectedStatus, Long expectedAdminId) {
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM production_jobs WHERE id = ?", String.class, jobId
        )).as("제작 작업 상태").isEqualTo(expectedStatus);

        assertThat(jdbcTemplate.queryForObject(
            "SELECT assigned_admin_id FROM support_rooms WHERE id = ?", Long.class, roomId
        )).as("상담방 담당자").isEqualTo(expectedAdminId);
    }

    private void assertSingleSubmissionRequestStored() {
        String eventKey = "SUBMISSION_REQUESTED:job:" + jobId;

        assertThat(assignedAdminHistory())
            .as("상담방 담당자 배정 이력")
            .containsExactly(adminId);

        assertThat(jdbcTemplate.query("""
            SELECT event_key, actor_id, to_status
            FROM work_events
            WHERE job_id = ? AND type = 'SUBMISSION_REQUESTED'
            """, (row, rowNumber) -> new StoredEvent(
            row.getString("event_key"),
            row.getLong("actor_id"),
            row.getString("to_status")
        ), jobId))
            .as("자료 제출 요청 업무 이력")
            .containsExactly(new StoredEvent(eventKey, adminId, "SUBMISSION_REQUIRED"));

        assertThat(jdbcTemplate.query("""
            SELECT member_id, event_key
            FROM notifications
            WHERE target_type = 'PRODUCTION_JOB'
              AND target_id = ?
              AND type = 'SUBMISSION_REQUESTED'
            """, (row, rowNumber) -> new StoredNotification(
            row.getLong("member_id"),
            row.getString("event_key")
        ), jobId))
            .as("자료 제출 요청 알림의 수신자와 이력 키")
            .containsExactly(new StoredNotification(customerId, eventKey));
    }

    private void assertNoSubmissionRequestStored() {
        assertThat(jdbcTemplate.queryForList("""
            SELECT id
            FROM work_events
            WHERE job_id = ? AND type = 'SUBMISSION_REQUESTED'
            """, Long.class, jobId))
            .as("신규 자료 제출 요청 업무 이력")
            .isEmpty();

        assertThat(jdbcTemplate.queryForList("""
            SELECT id
            FROM notifications
            WHERE target_type = 'PRODUCTION_JOB'
              AND target_id = ?
              AND type = 'SUBMISSION_REQUESTED'
            """, Long.class, jobId))
            .as("신규 자료 제출 요청 알림")
            .isEmpty();
    }

    private java.util.List<Long> assignedAdminHistory() {
        return jdbcTemplate.queryForList("""
            SELECT to_admin_id
            FROM support_assignments
            WHERE room_id = ?
            ORDER BY id
            """, Long.class, roomId);
    }

    private Long insertMember(Role role) {
        String subject = UUID.randomUUID().toString();

        jdbcTemplate.update("""
            INSERT INTO members (issuer, subject, email, role, status)
            VALUES (?, ?, ?, ?, 'ACTIVE')
            """,
            "https://accounts.google.com",
            subject,
            subject + "@example.com",
            role.name());

        return lastInsertedId();
    }

    private Long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private record StoredEvent(String eventKey, long actorId, String toStatus) {}

    private record StoredNotification(long memberId, String eventKey) {}
}
