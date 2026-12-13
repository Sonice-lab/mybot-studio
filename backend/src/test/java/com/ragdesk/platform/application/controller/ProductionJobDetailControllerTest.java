package com.ragdesk.platform.application.controller;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.support.service.SupportRoomService;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class ProductionJobDetailControllerTest {

    private static final String URL = "/api/v1/production-jobs/{jobId}";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private SupportRoomService supportRoomService;

    private long ownerId;
    private long jobId;
    private long roomId;

    @BeforeEach
    void setUp() {
        ownerId = createCustomer();
        long workspaceId = jdbc.queryForObject(
            "SELECT id FROM workspaces WHERE member_id = ?", Long.class, ownerId
        );
        long botId = chatbotService.createCandidateBot(workspaceId);
        roomId = supportRoomService.createProductionRoom(workspaceId, botId);

        jdbc.update("""
            INSERT INTO production_jobs (room_id, bot_id, kind, status, open_slot)
            VALUES (?, ?, 'INITIAL', 'CONSULTING', 1)
            """, roomId, botId);
        jobId = lastInsertedId();
    }

    @Test
    void 소유_고객은_제출_전_작업을_조회하고_운영자_전용_키는_받지_않는다()
        throws Exception {
        expectNoRelatedData(mockMvc.perform(detailAs(jobId, ownerId, "CLIENT")))
            .andExpect(jsonPath("$.data.id").value(Long.toString(jobId)))
            .andExpect(jsonPath("$.data.displayStatus").value("상담 중"))
            .andExpect(jsonPath("$.data.paymentSummary").doesNotHaveJsonPath());
    }

    @Test
    void 비담당_운영자는_상세를_조회하고_결제_요약_키를_받는다() throws Exception {
        long viewerId = insertMember("ADMIN");
        long assigneeId = insertMember("ADMIN");
        jdbc.update("""
            UPDATE support_rooms
            SET assigned_admin_id = ?, assigned_at = UTC_TIMESTAMP(6)
            WHERE id = ?
            """, assigneeId, roomId);

        expectNoRelatedData(mockMvc.perform(detailAs(jobId, viewerId, "ADMIN")))
            .andExpect(jsonPath("$.data.id").value(Long.toString(jobId)))
            .andExpect(jsonPath("$.data.assignedAdminId").value(Long.toString(assigneeId)))
            .andExpect(jsonPath("$.data.paymentSummary").hasJsonPath())
            .andExpect(jsonPath("$.data.paymentSummary").value(nullValue()))
            .andExpect(jsonPath("$.data.allowedActions").isEmpty());
    }

    @Test
    void 타_고객_작업과_미존재_작업은_동일한_404를_반환한다() throws Exception {
        long otherCustomerId = createCustomer();

        mockMvc.perform(detailAs(jobId, otherCustomerId, "CLIENT"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

        mockMvc.perform(detailAs(Long.MAX_VALUE, ownerId, "CLIENT"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

        mockMvc.perform(detailAs(Long.MAX_VALUE, insertMember("ADMIN"), "ADMIN"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void 로그인하지_않으면_401을_반환한다() throws Exception {
        mockMvc.perform(get(URL, jobId))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void 미배정_작업은_운영자가_최초_자료_요청을_할_수_있다() throws Exception {
        long adminId = insertMember("ADMIN");

        mockMvc.perform(detailAs(jobId, adminId, "ADMIN"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.allowedActions",
                contains("REQUEST_SUBMISSION")));

        mockMvc.perform(detailAs(jobId, ownerId, "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.allowedActions", contains("CANCEL_JOB")));
    }

    @Test
    void 자료_제출이_필요하면_고객에게_제출과_취소를_허용한다() throws Exception {
        jdbc.update("""
            UPDATE production_jobs SET status = 'SUBMISSION_REQUIRED' WHERE id = ?
            """, jobId);

        mockMvc.perform(detailAs(jobId, ownerId, "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.allowedActions",
                containsInAnyOrder("SUBMIT_MATERIALS", "CANCEL_JOB")));
    }

    private ResultActions expectNoRelatedData(ResultActions result) throws Exception {
        return result
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.latestSubmission").hasJsonPath())
            .andExpect(jsonPath("$.data.latestSubmission").value(nullValue()))
            .andExpect(jsonPath("$.data.latestQuote").hasJsonPath())
            .andExpect(jsonPath("$.data.latestQuote").value(nullValue()))
            .andExpect(jsonPath("$.data.pendingOrder").hasJsonPath())
            .andExpect(jsonPath("$.data.pendingOrder").value(nullValue()))
            .andExpect(jsonPath("$.data.allowedActions").isArray());
    }

    private MockHttpServletRequestBuilder detailAs(long id, long memberId, String role) {
        return get(URL, id)
            .header("X-Dev-User-Id", Long.toString(memberId))
            .header("X-Dev-Role", role);
    }

    private long createCustomer() {
        long memberId = insertMember("CLIENT");
        jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        return memberId;
    }

    private long insertMember(String role) {
        String subject = UUID.randomUUID().toString();
        jdbc.update("""
            INSERT INTO members (issuer, subject, email, role, status)
            VALUES (?, ?, ?, ?, 'ACTIVE')
            """, "https://accounts.google.com", subject, subject + "@example.com", role);
        return lastInsertedId();
    }

    private long lastInsertedId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
