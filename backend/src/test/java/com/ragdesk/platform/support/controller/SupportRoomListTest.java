package com.ragdesk.platform.support.controller;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ragdesk.platform.TestcontainersConfiguration;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class SupportRoomListTest {

    private static final String PATH = "/api/v1/support-rooms";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long adminId;
    private long customerId;
    private final String[] roomIds = new String[6];

    @BeforeEach
    void setUp() {
        adminId = insertMember("ADMIN");
        customerId = insertMember("CLIENT");
        long otherCustomerId = insertMember("CLIENT");

        long workspaceId = insertWorkspace(customerId);
        long otherWorkspaceId = insertWorkspace(otherCustomerId);

        for (int i = 0; i < roomIds.length; i++) {
            long ownerWorkspaceId = i < 3 ? workspaceId : otherWorkspaceId;
            roomIds[i] = Long.toString(insertProductionRoom(ownerWorkspaceId));
        }
    }

    @Test
    void paginatesRoomsWithTheSameLastActivityTimeByDescendingId() throws Exception {
        String cursor = firstAdminPageCursor();

        mockMvc.perform(listAs(adminId, "ADMIN").param("cursor", cursor))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].id", contains(roomIds[0])))
            .andExpect(jsonPath("$.data.hasMore").value(false))
            .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
    }

    @Test
    void clientOnlySeesRoomsInTheirOwnWorkspace() throws Exception {
        mockMvc.perform(listAs(customerId, "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].id",
                contains(roomIds[2], roomIds[1], roomIds[0])))
            .andExpect(jsonPath("$.data.hasMore").value(false))
            .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
    }

    @Test
    void rejectsCursorReusedWithDifferentStatusFilter() throws Exception {
        String cursor = firstAdminPageCursor();

        mockMvc.perform(listAs(adminId, "ADMIN")
                .param("cursor", cursor)
                .param("status", "CLOSED"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    private String firstAdminPageCursor() throws Exception {
        String response = mockMvc.perform(listAs(adminId, "ADMIN"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].id",
                contains(roomIds[5], roomIds[4], roomIds[3], roomIds[2], roomIds[1])))
            .andExpect(jsonPath("$.data.hasMore").value(true))
            .andExpect(jsonPath("$.data.nextCursor").isNotEmpty())
            .andReturn()
            .getResponse()
            .getContentAsString();

        return JsonPath.read(response, "$.data.nextCursor");
    }

    private MockHttpServletRequestBuilder listAs(long memberId, String role) {
        return get(PATH)
            .header("X-Dev-User-Id", Long.toString(memberId))
            .header("X-Dev-Role", role)
            .param("type", "PRODUCTION")
            .param("limit", "5");
    }

    private long insertMember(String role) {
        String subject = UUID.randomUUID().toString();
        jdbcTemplate.update("""
            INSERT INTO members (issuer, subject, email, name, phone, role, status)
            VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE')
            """, "support-list-test", subject, subject + "@example.com",
            "테스트 회원", "010-0000-0001", role);
        return lastInsertedId();
    }

    private long insertWorkspace(long memberId) {
        jdbcTemplate.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        return lastInsertedId();
    }

    private long insertProductionRoom(long workspaceId) {
        jdbcTemplate.update("""
            INSERT INTO bots (workspace_id, public_id, lifecycle)
            VALUES (?, ?, 'DRAFT')
            """, workspaceId, UUID.randomUUID().toString());
        long botId = lastInsertedId();

        jdbcTemplate.update("""
            INSERT INTO support_rooms
                (workspace_id, bot_id, type, status, created_at, last_activity_at)
            VALUES (?, ?, 'PRODUCTION', 'OPEN',
                    '2026-12-05 12:00:00.123456', '2026-12-05 12:00:00.123456')
            """, workspaceId, botId);
        return lastInsertedId();
    }

    private long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
