package com.ragdesk.platform.support.controller;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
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
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class SupportRoomMessagesTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SupportRoomService supportRoomService;

    private long ownerId;
    private long otherCustomerId;
    private long roomId;

    @BeforeEach
    void setUp() {
        ownerId = insertCustomerWithWorkspace();
        otherCustomerId = insertCustomerWithWorkspace();

        long workspaceId = jdbcTemplate.queryForObject(
            "SELECT id FROM workspaces WHERE member_id = ?",
            Long.class,
            ownerId
        );

        jdbcTemplate.update("""
            INSERT INTO bots (workspace_id, public_id, lifecycle)
            VALUES (?, ?, ?)
            """, workspaceId, UUID.randomUUID().toString(), "DRAFT");
        long botId = lastInsertedId();

        roomId = supportRoomService.createProductionRoom(workspaceId, botId).getId();

        // 실제 조회가 seq 순으로 정렬하는지 확인하기 위해 삽입 순서를 섞습니다.
        for (int seq : new int[] {5, 1, 4, 2, 3}) {
            jdbcTemplate.update("""
                INSERT INTO support_messages
                    (room_id, sender_id, seq, client_message_id, body)
                VALUES (?, ?, ?, ?, ?)
                """, roomId, ownerId, seq, UUID.randomUUID().toString(), "메시지 " + seq);
        }

        jdbcTemplate.update(
            "UPDATE support_rooms SET next_seq = ? WHERE id = ?", 6, roomId
        );
    }

    @Test
    void returnsMessagesAfterCursorInSequenceOrder() throws Exception {
        requestMessages(ownerId, 2, 2)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.messages[*].seq", contains("3", "4")))
            .andExpect(jsonPath("$.data.hasMore").value(true));
    }

    @Test
    void returnsFalseForHasMoreOnLastPage() throws Exception {
        requestMessages(ownerId, 4, 2)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.messages[*].seq", contains("5")))
            .andExpect(jsonPath("$.data.hasMore").value(false));
    }

    @Test
    void returnsNotFoundForCustomerFromAnotherWorkspace() throws Exception {
        requestMessages(otherCustomerId, 0, 2)
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    private ResultActions requestMessages(long memberId, long afterSeq, int limit)
        throws Exception {
        return mockMvc.perform(get("/api/v1/support-rooms/{roomId}/messages", roomId)
            .header("X-Dev-User-Id", Long.toString(memberId))
            .header("X-Dev-Role", "CLIENT")
            .param("afterSeq", Long.toString(afterSeq))
            .param("limit", Integer.toString(limit)));
    }

    private long insertCustomerWithWorkspace() {
        String subject = UUID.randomUUID().toString();
        jdbcTemplate.update("""
            INSERT INTO members (issuer, subject, email, name, phone, role, status)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """, "support-test", subject, subject + "@example.com",
            "테스트 고객", "010-0000-0001", "CLIENT", "ACTIVE");

        long memberId = lastInsertedId();
        jdbcTemplate.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        return memberId;
    }

    private long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
