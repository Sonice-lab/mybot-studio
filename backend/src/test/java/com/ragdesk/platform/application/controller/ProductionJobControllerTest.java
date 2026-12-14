package com.ragdesk.platform.application.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.RequestIdFilter;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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

        assertSingleApplicationStored(job);
    }

    @Test
    void 제작_신청으로_생성한_후보_챗봇은_최초_승인_전_고객_챗봇_목록에_노출되지_않는다()
        throws Exception {
        mockMvc.perform(asUser(customerId, Role.CLIENT))
            .andExpect(status().isCreated());

        StoredJob job = findStoredJob();
        long botId = Long.parseLong(job.botId());

        assertThat(jdbcTemplate.queryForObject(
            "SELECT lifecycle FROM bots WHERE id = ?",
            String.class, botId
        )).isEqualTo("PROVISIONING");

        assertThat(jdbcTemplate.queryForObject(
            "SELECT public_id FROM bots WHERE id = ?",
            String.class, botId
        )).isNotBlank();

        mockMvc.perform(get("/api/v1/bots")
                .header("X-Dev-User-Id", customerId.toString())
                .header("X-Dev-Role", Role.CLIENT.name()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items").isArray())
            .andExpect(jsonPath("$.data.items").isEmpty());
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

        assertSingleApplicationStored(originalJob);
    }

    @ParameterizedTest
    @EnumSource(
        value = ProductionJobStatus.class,
        names = {"COMPLETED", "CANCELED", "REFUNDED"}
    )
    void 기존_최초_작업이_종료되면_다시_신청할_수_있다(
        ProductionJobStatus terminalStatus
    ) throws Exception {
        mockMvc.perform(asUser(customerId, Role.CLIENT))
            .andExpect(status().isCreated());

        StoredJob originalJob = findStoredJob();
        long originalJobId = Long.parseLong(originalJob.jobId());

        int updatedRows = jdbcTemplate.update("""
            UPDATE production_jobs
            SET status = ?, open_slot = NULL
            WHERE id = ?
            """, terminalStatus.name(), originalJobId);
        assertThat(updatedRows).isEqualTo(1);

        ResultActions response = mockMvc.perform(asUser(customerId, Role.CLIENT))
            .andExpect(status().isCreated());

        assertThat(countWorkspaceJobs()).isEqualTo(2L);

        StoredJob newJob = findOnlyActiveInitialJob();

        response
            .andExpect(jsonPath("$.data.id").isString())
            .andExpect(jsonPath("$.data.id").value(newJob.jobId()))
            .andExpect(jsonPath("$.data.id").value(not(originalJob.jobId())))
            .andExpect(jsonPath("$.data.kind").value("INITIAL"))
            .andExpect(jsonPath("$.data.status").value("CONSULTING"))
            .andExpect(jsonPath("$.data.roomId").isString())
            .andExpect(jsonPath("$.data.roomId").value(newJob.roomId()))
            .andExpect(jsonPath("$.data.roomId").value(not(originalJob.roomId())));

        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM production_jobs WHERE id = ?",
            String.class, originalJobId
        )).isEqualTo(terminalStatus.name());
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

    private StoredJob findOnlyActiveInitialJob() {
        return jdbcTemplate.queryForObject("""
            SELECT job.id, job.bot_id, job.room_id
            FROM production_jobs job
            JOIN support_rooms room ON room.id = job.room_id
            WHERE room.workspace_id = ?
              AND job.kind = 'INITIAL'
              AND job.status NOT IN ('COMPLETED', 'CANCELED', 'REFUNDED')
            """, (resultSet, rowNum) -> new StoredJob(
            resultSet.getString("id"),
            resultSet.getString("bot_id"),
            resultSet.getString("room_id")
        ), workspaceId);
    }

    private void assertSingleApplicationStored(StoredJob job) {
        long jobId = Long.parseLong(job.jobId());

        assertThat(countWorkspaceJobs())
            .as("제작 작업 수")
            .isEqualTo(1L);

        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM bots WHERE workspace_id = ?",
            Long.class, workspaceId
        )).as("후보 챗봇 수").isEqualTo(1L);

        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM support_rooms WHERE workspace_id = ?",
            Long.class, workspaceId
        )).as("상담방 수").isEqualTo(1L);

        assertThat(jdbcTemplate.queryForList("""
            SELECT event_key
            FROM work_events
            WHERE job_id = ?
            """, String.class, jobId
        )).as("신청 이력 키").containsExactly("job-applied:" + jobId);

        assertThat(jdbcTemplate.queryForList("""
            SELECT event_key
            FROM notifications
            WHERE member_id = ?
              AND target_type = 'PRODUCTION_JOB'
              AND target_id = ?
              AND type = 'PRODUCTION_REQUESTED'
            """, String.class, adminId, jobId
        )).as("운영자 제작 신청 알림 키").containsExactly("job-applied:" + jobId);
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
