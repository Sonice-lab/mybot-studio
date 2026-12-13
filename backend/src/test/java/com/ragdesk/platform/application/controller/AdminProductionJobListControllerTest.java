package com.ragdesk.platform.application.controller;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.support.service.SupportRoomService;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class AdminProductionJobListControllerTest {

    private static final String URL = "/api/v1/production-jobs";
    private static final LocalDateTime CREATED_AT =
        LocalDateTime.of(2026, 12, 10, 3, 0, 0, 123_456_000);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private SupportRoomService supportRoomService;

    @Test
    void 운영자는_미배정과_다른_운영자의_작업을_조회하고_고객은_본인_작업만_조회한다()
        throws Exception {
        long adminId = insertMember("ADMIN", null);
        long assignedAdminId = insertMember("ADMIN", null);
        Customer first = createCustomer("첫 번째 고객");
        Customer second = createCustomer("두 번째 고객");
        Job unassigned = insertJob(first, "INITIAL", "CONSULTING", CREATED_AT);
        Job assigned = insertJob(
            second, "INITIAL", "REVIEWING", CREATED_AT.plusSeconds(1)
        );

        jdbc.update("""
            UPDATE support_rooms
            SET assigned_admin_id = ?, assigned_at = UTC_TIMESTAMP(6)
            WHERE id = ?
            """, assignedAdminId, assigned.roomId());

        jdbc.update("""
            INSERT INTO submissions (
                job_id, version, object_key, filename, size_bytes, page_count,
                sha256, site_name, contact_text, submitted_by
            )
            VALUES (?, 1, ?, 'guide.pdf', 1000, 1, ?, '테스트 사이트', '문의처', ?)
            """, assigned.id(), UUID.randomUUID().toString(),
            new byte[32], second.memberId());
        long submissionId = lastInsertedId();
        jdbc.update("""
            UPDATE production_jobs SET current_submission_id = ? WHERE id = ?
            """, submissionId, assigned.id());

        mockMvc.perform(listAs(adminId, "ADMIN"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].id", contains(
                assigned.idText(), unassigned.idText())))
            .andExpect(jsonPath("$.data.items[0].assignedAdminId")
                .value(Long.toString(assignedAdminId)))
            .andExpect(jsonPath("$.data.items[0].customerName").value("두 번째 고객"))
            .andExpect(jsonPath("$.data.items[0].siteName").value("테스트 사이트"))
            .andExpect(jsonPath("$.data.items[1].assignedAdminId").value(nullValue()))
            .andExpect(jsonPath("$.data.items[1].customerName").value("첫 번째 고객"))
            .andExpect(jsonPath("$.data.items[1].siteName").hasJsonPath())
            .andExpect(jsonPath("$.data.items[1].siteName").value(nullValue()));

        mockMvc.perform(listAs(second.memberId(), "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].id", contains(assigned.idText())))
            .andExpect(jsonPath("$.data.items[0].customerName").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.items[0].siteName").doesNotHaveJsonPath());
    }

    @Test
    void 운영자_목록은_상태와_종류로_필터링하고_ID_내림차순으로_페이지를_반환한다()
        throws Exception {
        long adminId = insertMember("ADMIN", null);
        Customer first = createCustomer("첫 번째 고객");
        Customer second = createCustomer("두 번째 고객");
        Job lowerId = insertJob(first, "INITIAL", "COMPLETED", CREATED_AT);
        Job higherId = insertJob(second, "INITIAL", "COMPLETED", CREATED_AT);
        insertJob(first, "REPLACEMENT", "COMPLETED", CREATED_AT.plusSeconds(1));
        insertJob(second, "INITIAL", "CONSULTING", CREATED_AT.plusSeconds(2));

        String body = mockMvc.perform(listAs(adminId, "ADMIN")
                .param("status", "COMPLETED")
                .param("kind", "INITIAL")
                .param("limit", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].id", contains(higherId.idText())))
            .andExpect(jsonPath("$.data.nextCursor").isNotEmpty())
            .andReturn().getResponse().getContentAsString();
        String cursor = JsonPath.read(body, "$.data.nextCursor");

        mockMvc.perform(listAs(adminId, "ADMIN")
                .param("status", "COMPLETED")
                .param("kind", "INITIAL")
                .param("cursor", cursor)
                .param("limit", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].id", contains(lowerId.idText())))
            .andExpect(jsonPath("$.data.nextCursor").hasJsonPath())
            .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));

        mockMvc.perform(listAs(first.memberId(), "CLIENT")
                .param("status", "COMPLETED")
                .param("kind", "INITIAL")
                .param("cursor", cursor))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 운영자_필터에_해당하는_작업이_없으면_빈_목록을_반환한다() throws Exception {
        long adminId = insertMember("ADMIN", null);
        Customer customer = createCustomer("고객");
        insertJob(customer, "INITIAL", "CONSULTING", CREATED_AT);

        mockMvc.perform(listAs(adminId, "ADMIN").param("status", "COMPLETED"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items").isArray())
            .andExpect(jsonPath("$.data.items").isEmpty())
            .andExpect(jsonPath("$.data.nextCursor").hasJsonPath())
            .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
    }

    private MockHttpServletRequestBuilder listAs(long memberId, String role) {
        return get(URL)
            .header("X-Dev-User-Id", Long.toString(memberId))
            .header("X-Dev-Role", role);
    }

    private Customer createCustomer(String name) {
        long memberId = insertMember("CLIENT", name);
        jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        return new Customer(memberId, lastInsertedId());
    }

    private long insertMember(String role, String name) {
        String subject = UUID.randomUUID().toString();
        jdbc.update("""
            INSERT INTO members (issuer, subject, email, role, status, name)
            VALUES (?, ?, ?, ?, 'ACTIVE', ?)
            """, "https://accounts.google.com", subject,
            subject + "@example.com", role, name);
        return lastInsertedId();
    }

    private Job insertJob(
        Customer owner,
        String kind,
        String jobStatus,
        LocalDateTime createdAt
    ) {
        long botId = chatbotService.createCandidateBot(owner.workspaceId());
        long roomId = supportRoomService.createProductionRoom(owner.workspaceId(), botId);
        Integer openSlot = "COMPLETED".equals(jobStatus) ? null : 1;

        jdbc.update("""
            INSERT INTO production_jobs (room_id, bot_id, kind, status, open_slot, created_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """, roomId, botId, kind, jobStatus, openSlot, createdAt);

        return new Job(lastInsertedId(), roomId);
    }

    private long lastInsertedId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private record Customer(long memberId, long workspaceId) {
    }

    private record Job(long id, long roomId) {
        String idText() {
            return Long.toString(id);
        }
    }
}
