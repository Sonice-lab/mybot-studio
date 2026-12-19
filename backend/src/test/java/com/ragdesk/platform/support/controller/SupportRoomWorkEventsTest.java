package com.ragdesk.platform.support.controller;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.DevLoginFilter;
import com.ragdesk.platform.global.auth.Role;
import java.util.ArrayList;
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
class SupportRoomWorkEventsTest {

    private static final String PATH = "/api/v1/support-rooms/{roomId}/work-events";
    private static final String PUBLIC_REVISION_REASON = "고객 문의처를 추가해 주세요.";
    private static final String INTERNAL_REASON = "견적 산정 내부 메모";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    private long ownerId;
    private long otherCustomerId;
    private long adminId;
    private long roomId;
    private long emptyRoomId;
    private long jobId;

    @BeforeEach
    void setUp() {
        ownerId = insertMember(Role.CLIENT);
        otherCustomerId = insertMember(Role.CLIENT);
        adminId = insertMember(Role.ADMIN);

        jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", ownerId);
        long workspaceId = lastInsertedId();

        jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", otherCustomerId);

        jdbc.update("""
            INSERT INTO bots (workspace_id, public_id, lifecycle)
            VALUES (?, ?, 'DRAFT')
            """, workspaceId, UUID.randomUUID().toString());
        long botId = lastInsertedId();

        jdbc.update("""
            INSERT INTO support_rooms
                (workspace_id, bot_id, type, status, last_activity_at)
            VALUES (?, ?, 'PRODUCTION', 'OPEN', UTC_TIMESTAMP(6))
            """, workspaceId, botId);
        roomId = lastInsertedId();

        jdbc.update("""
            INSERT INTO production_jobs (room_id, bot_id, kind, status)
            VALUES (?, ?, 'NEW', 'REVIEWING')
            """, roomId, botId);
        jobId = lastInsertedId();

        jdbc.update("""
            INSERT INTO support_rooms
                (workspace_id, type, status, last_activity_at)
            VALUES (?, 'GENERAL', 'OPEN', UTC_TIMESTAMP(6))
            """, workspaceId);
        emptyRoomId = lastInsertedId();
    }

    @Test
    void clientSeesOnlyPublicEventsAndRevisionReason() throws Exception {
        insertWorkEvent("QUOTE_REGISTERED", "REVIEWING", "QUOTED", INTERNAL_REASON);
        insertWorkEvent(
            "REVISION_REQUESTED", "REVIEWING", "REVISION_REQUIRED", PUBLIC_REVISION_REASON
        );
        insertWorkEvent("INTERNAL_TEST_EVENT", null, null, "비공개 메모");

        mockMvc.perform(listAs(roomId, ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].type",
                contains("REVISION_REQUESTED", "QUOTE_REGISTERED")))
            .andExpect(jsonPath("$.data.items[0].jobId").value(Long.toString(jobId)))
            .andExpect(jsonPath("$.data.items[0].fromStatus").value("REVIEWING"))
            .andExpect(jsonPath("$.data.items[0].toStatus").value("REVISION_REQUIRED"))
            .andExpect(jsonPath("$.data.items[0].createdAt").value("2026-12-08T03:30:00Z"))
            .andExpect(jsonPath("$.data.items[0].reason").value(PUBLIC_REVISION_REASON))
            .andExpect(jsonPath("$.data.items[0].actorId").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.items[0].detail").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.items[0].eventKey").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.items[1].reason").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
    }

    @Test
    void adminSeesActorAndStoredReasonForWorkCardEvents() throws Exception {
        insertWorkEvent("QUOTE_REGISTERED", "REVIEWING", "QUOTED", INTERNAL_REASON);
        insertWorkEvent("INTERNAL_TEST_EVENT", null, null, "카드 이력 범위 외");

        mockMvc.perform(listAs(roomId, adminId, Role.ADMIN))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].type", contains("QUOTE_REGISTERED")))
            .andExpect(jsonPath("$.data.items[0].actorId").value(Long.toString(adminId)))
            .andExpect(jsonPath("$.data.items[0].reason").value(INTERNAL_REASON))
            .andExpect(jsonPath("$.data.items[0].detail").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.items[0].eventKey").doesNotHaveJsonPath());
    }

    @Test
    void clientSeesQuoteAgreedExpiredAndPaymentConfirmedEvents() throws Exception {
        insertWorkEvent("QUOTE_AGREED", null, null, INTERNAL_REASON);
        insertWorkEvent("QUOTE_EXPIRED", null, null, INTERNAL_REASON);
        insertWorkEvent("PAYMENT_CONFIRMED", null, null, INTERNAL_REASON);
        insertWorkEvent("INTERNAL_TEST_EVENT", null, null, INTERNAL_REASON);

        mockMvc.perform(listAs(roomId, ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].type", contains(
                "PAYMENT_CONFIRMED",
                "QUOTE_EXPIRED",
                "QUOTE_AGREED"
            )))
            .andExpect(jsonPath("$.data.items[*].actorId").isEmpty())
            .andExpect(jsonPath("$.data.items[*].reason").isEmpty())
            .andExpect(jsonPath("$.data.items[*].eventKey").isEmpty())
            .andExpect(jsonPath("$.data.items[*].detail").isEmpty())
            .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
    }

    @Test
    void adminSeesQuoteAgreedExpiredAndPaymentConfirmedEvents() throws Exception {
        insertWorkEvent("QUOTE_AGREED", null, null, INTERNAL_REASON);
        insertWorkEvent("QUOTE_EXPIRED", null, null, INTERNAL_REASON);
        insertWorkEvent("PAYMENT_CONFIRMED", null, null, INTERNAL_REASON);
        insertWorkEvent("INTERNAL_TEST_EVENT", null, null, INTERNAL_REASON);

        mockMvc.perform(listAs(roomId, adminId, Role.ADMIN))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].type", contains(
                "PAYMENT_CONFIRMED",
                "QUOTE_EXPIRED",
                "QUOTE_AGREED"
            )))
            .andExpect(jsonPath("$.data.items[*].actorId", contains(
                Long.toString(adminId),
                Long.toString(adminId),
                Long.toString(adminId)
            )))
            .andExpect(jsonPath("$.data.items[*].reason", contains(
                INTERNAL_REASON,
                INTERNAL_REASON,
                INTERNAL_REASON
            )))
            .andExpect(jsonPath("$.data.items[*].eventKey").isEmpty())
            .andExpect(jsonPath("$.data.items[*].detail").isEmpty())
            .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
    }

    @Test
    void rejectsAnotherCustomerBeforeValidatingCursor() throws Exception {
        mockMvc.perform(listAs(roomId, otherCustomerId, Role.CLIENT)
                .param("cursor", "invalid-cursor"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void returnsEmptyPageForAccessibleRoomWithoutHistory() throws Exception {
        mockMvc.perform(listAs(emptyRoomId, ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items", hasSize(0)))
            .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
    }

    @Test
    void paginatesVisibleEventsWithSameTimestampByDescendingId() throws Exception {
        var newerPageIds = new ArrayList<String>();
        String oldestId = insertWorkEvent(
            "SUBMISSION_RECEIVED", "SUBMISSION_REQUIRED", "REVIEWING", null
        );

        for (int i = 0; i < 30; i++) {
            newerPageIds.add(insertWorkEvent(
                "SUBMISSION_RECEIVED", "REVISION_REQUIRED", "REVIEWING", null
            ));
        }

        // 공개 범위 밖의 최신 행이 페이지 크기에 포함되지 않는지 확인
        insertWorkEvent("INTERNAL_TEST_EVENT", null, null, "비공개 메모");

        String response = mockMvc.perform(listAs(roomId, ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].id",
                contains(newerPageIds.reversed().toArray(String[]::new))))
            .andExpect(jsonPath("$.data.nextCursor").isNotEmpty())
            .andReturn()
            .getResponse()
            .getContentAsString();

        String cursor = JsonPath.read(response, "$.data.nextCursor");

        mockMvc.perform(listAs(roomId, ownerId, Role.CLIENT).param("cursor", cursor))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].id", contains(oldestId)))
            .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));

        mockMvc.perform(listAs(emptyRoomId, ownerId, Role.CLIENT).param("cursor", cursor))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(listAs(roomId, adminId, Role.ADMIN).param("cursor", cursor))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    private MockHttpServletRequestBuilder listAs(long targetRoomId, long memberId, Role role) {
        return get(PATH, targetRoomId)
            .header(DevLoginFilter.USER_ID_HEADER, Long.toString(memberId))
            .header(DevLoginFilter.ROLE_HEADER, role.name());
    }

    private long insertMember(Role role) {
        String subject = UUID.randomUUID().toString();

        jdbc.update("""
            INSERT INTO members (issuer, subject, email, name, phone, role, status)
            VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE')
            """, "support-work-events-test", subject, subject + "@example.com",
            "테스트 회원", "010-0000-0001", role.name());

        return lastInsertedId();
    }

    private String insertWorkEvent(String type, String fromStatus, String toStatus, String reason) {
        jdbc.update("""
            INSERT INTO work_events
                (job_id, actor_id, type, from_status, to_status, reason, event_key, detail, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, JSON_OBJECT('internal', 'test-only'),
                    '2026-12-08 03:30:00.000000')
            """, jobId, adminId, type, fromStatus, toStatus, reason, UUID.randomUUID().toString());

        return Long.toString(lastInsertedId());
    }

    private long lastInsertedId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
