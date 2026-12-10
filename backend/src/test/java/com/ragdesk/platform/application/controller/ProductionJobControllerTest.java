package com.ragdesk.platform.application.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.RequestIdFilter;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ProductionJobControllerTest {

    private static final String URL = "/api/v1/production-jobs";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transaction;
    private Long customerId;
    private Long workspaceId;
    private Long adminId;
    private Long incompleteCustomerId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {
            customerId = insertMember(Role.CLIENT, "ACTIVE");
            jdbcTemplate.update(
                "INSERT INTO workspaces (member_id) VALUES (?)", customerId);
            workspaceId = lastInsertedId();

            adminId = insertMember(Role.ADMIN, "ACTIVE");
            incompleteCustomerId = insertMember(Role.CLIENT, "PROFILE_REQUIRED");
        });
    }

    @AfterEach
    void cleanUp() {
        transaction.executeWithoutResult(status -> {
            jdbcTemplate.update("""
                DELETE notification
                FROM notifications notification
                JOIN production_jobs job ON job.id = notification.target_id
                JOIN support_rooms room ON room.id = job.room_id
                WHERE room.workspace_id = ?
                  AND notification.target_type = 'PRODUCTION_JOB'
                  AND notification.type = 'PRODUCTION_REQUESTED'
                """, workspaceId);

            jdbcTemplate.update("""
                DELETE event
                FROM work_events event
                JOIN production_jobs job ON job.id = event.job_id
                JOIN support_rooms room ON room.id = job.room_id
                WHERE room.workspace_id = ?
                """, workspaceId);

            jdbcTemplate.update("""
                DELETE job
                FROM production_jobs job
                JOIN support_rooms room ON room.id = job.room_id
                WHERE room.workspace_id = ?
                """, workspaceId);

            jdbcTemplate.update(
                "DELETE FROM support_rooms WHERE workspace_id = ?", workspaceId);
            jdbcTemplate.update(
                "DELETE FROM bots WHERE workspace_id = ?", workspaceId);
            jdbcTemplate.update(
                "DELETE FROM workspaces WHERE id = ?", workspaceId);
            jdbcTemplate.update(
                "DELETE FROM members WHERE id IN (?, ?, ?)",
                customerId, adminId, incompleteCustomerId);
        });
    }

    @Test
    void 최초_신청은_201과_신규_상담방_ID를_반환한다() throws Exception {
        ResultActions response = mockMvc.perform(asUser(customerId, Role.CLIENT))
            .andExpect(status().isCreated());

        StoredJob job = findStoredJob();

        response
            .andExpect(jsonPath("$.data.id").isString())
            .andExpect(jsonPath("$.data.id").value(job.jobId()))
            .andExpect(jsonPath("$.data.kind").value("INITIAL"))
            .andExpect(jsonPath("$.data.botId").isString())
            .andExpect(jsonPath("$.data.botId").value(job.botId()))
            .andExpect(jsonPath("$.data.roomId").isString())
            .andExpect(jsonPath("$.data.roomId").value(job.roomId()))
            .andExpect(jsonPath("$.data.status").value("CONSULTING"))
            .andExpect(jsonPath("$.data.displayStatus").value("상담 중"))
            .andExpect(jsonPath("$.data.assignedAdminId").hasJsonPath())
            .andExpect(jsonPath("$.data.assignedAdminId").value(nullValue()))
            .andExpect(jsonPath("$.data.createdAt").isNotEmpty())
            .andExpect(jsonPath("$.data.updatedAt").isNotEmpty());
    }

    @Test
    void 중복_신청은_409와_기존_작업_및_상담방_ID를_반환한다() throws Exception {
        mockMvc.perform(asUser(customerId, Role.CLIENT))
            .andExpect(status().isCreated());

        StoredJob originalJob = findStoredJob();

        mockMvc.perform(asUser(customerId, Role.CLIENT))
            .andExpect(status().isConflict())
            .andExpect(header().exists(RequestIdFilter.HEADER))
            .andExpect(jsonPath("$.code").value("INITIAL_JOB_EXISTS"))
            .andExpect(jsonPath("$.message").isNotEmpty())
            .andExpect(jsonPath("$.requestId").isNotEmpty())
            .andExpect(jsonPath("$.detail.jobId").isString())
            .andExpect(jsonPath("$.detail.jobId").value(originalJob.jobId()))
            .andExpect(jsonPath("$.detail.roomId").isString())
            .andExpect(jsonPath("$.detail.roomId").value(originalJob.roomId()));

        assertThat(countWorkspaceJobs()).isEqualTo(1L);
    }

    @Test
    void 비로그인_요청은_401을_반환한다() throws Exception {
        mockMvc.perform(applicationRequest())
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        assertThat(countWorkspaceJobs()).isZero();
    }

    @Test
    void 운영자는_신청할_수_없다() throws Exception {
        mockMvc.perform(asUser(adminId, Role.ADMIN))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        assertThat(countWorkspaceJobs()).isZero();
    }

    @Test
    void 필수정보_미완료_고객은_PROFILE_REQUIRED를_받는다() throws Exception {
        mockMvc.perform(asUser(incompleteCustomerId, Role.CLIENT))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("PROFILE_REQUIRED"));

        assertThat(countWorkspaceJobs()).isZero();
    }

    private MockHttpServletRequestBuilder applicationRequest() {
        return post(URL)
            .with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{}");
    }

    private MockHttpServletRequestBuilder asUser(Long userId, Role role) {
        return applicationRequest()
            .header("X-Dev-User-Id", userId.toString())
            .header("X-Dev-Role", role.name());
    }

    private StoredJob findStoredJob() {
        return jdbcTemplate.queryForObject("""
            SELECT job.id, job.bot_id, job.room_id
            FROM production_jobs job
            JOIN support_rooms room ON room.id = job.room_id
            WHERE room.workspace_id = ?
            """, (resultSet, rowNum) -> new StoredJob(
            resultSet.getString("id"),
            resultSet.getString("bot_id"),
            resultSet.getString("room_id")
        ), workspaceId);
    }

    private Long countWorkspaceJobs() {
        return jdbcTemplate.queryForObject("""
            SELECT COUNT(*)
            FROM production_jobs job
            JOIN support_rooms room ON room.id = job.room_id
            WHERE room.workspace_id = ?
            """, Long.class, workspaceId);
    }

    private Long insertMember(Role role, String memberStatus) {
        String subject = UUID.randomUUID().toString();

        jdbcTemplate.update("""
            INSERT INTO members (issuer, subject, email, role, status)
            VALUES (?, ?, ?, ?, ?)
            """,
            "https://accounts.google.com",
            subject,
            subject + "@example.com",
            role.name(),
            memberStatus);

        return lastInsertedId();
    }

    private Long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private record StoredJob(String jobId, String botId, String roomId) {
    }
}
