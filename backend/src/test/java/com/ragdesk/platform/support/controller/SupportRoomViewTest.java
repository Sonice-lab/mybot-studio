package com.ragdesk.platform.support.controller;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.DevLoginFilter;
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
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class SupportRoomViewTest {

    private static final String ROOMS_PATH = "/api/v1/support-rooms";
    private static final String ASSIGNED_ADMIN_NAME = "담당 운영자";
    private static final String LAST_MESSAGE_TEXT = "순번 2의 상담 메시지";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    private long ownerId;
    private long workspaceId;
    private long assignedAdminId;
    private long otherAdminId;
    private long roomId;
    private long lastMessageId;

    @BeforeEach
    void setUp() {
        ownerId = insertMember("CLIENT", "상담 고객");
        assignedAdminId = insertMember("ADMIN", ASSIGNED_ADMIN_NAME);
        otherAdminId = insertMember("ADMIN", "비담당 운영자");

        jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", ownerId);
        workspaceId = lastInsertedId();
        roomId = insertProductionRoom(workspaceId);

        jdbc.update("""
            UPDATE support_rooms
            SET assigned_admin_id = ?,
                assigned_at = UTC_TIMESTAMP(6),
                last_admin_action_at = UTC_TIMESTAMP(6),
                next_seq = 3
            WHERE id = ?
            """, assignedAdminId, roomId);

        lastMessageId = insertMessage(2, ownerId, LAST_MESSAGE_TEXT);
        insertMessage(1, assignedAdminId, "순번 1의 상담 메시지");
    }

    @Test
    void ownerListIncludesAssignedAdminAndLastMessage() throws Exception {
        ResultActions result = mockMvc.perform(get(ROOMS_PATH)
                .header(DevLoginFilter.USER_ID_HEADER, Long.toString(ownerId))
                .header(DevLoginFilter.ROLE_HEADER, "CLIENT")
                .param("type", "PRODUCTION"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items.length()").value(1));

        expectPopulatedRoom(result, "$.data.items[0]", true);
    }

    @Test
    void assignedAdminDetailAllowsSending() throws Exception {
        ResultActions result = getDetail(roomId, assignedAdminId, "ADMIN")
            .andExpect(status().isOk());

        expectPopulatedRoom(result, "$.data", true);
    }

    @Test
    void anotherAdminCanReadRoomDetailButCannotSend() throws Exception {
        ResultActions result = getDetail(roomId, otherAdminId, "ADMIN")
            .andExpect(status().isOk());

        expectPopulatedRoom(result, "$.data", false);
    }

    @Test
    void emptyUnassignedRoomHasNoLastMessageAndZeroLastSeq() throws Exception {
        long emptyRoomId = insertProductionRoom(workspaceId);

        getDetail(emptyRoomId, ownerId, "CLIENT")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.id").value(Long.toString(emptyRoomId)))
            .andExpect(jsonPath("$.data.assignedAdmin").value(nullValue()))
            .andExpect(jsonPath("$.data.canSend").value(true))
            .andExpect(jsonPath("$.data.lastMessage").value(nullValue()))
            .andExpect(jsonPath("$.data.lastSeq").value("0"));
    }

    private ResultActions getDetail(long targetRoomId, long memberId, String role)
        throws Exception {
        return mockMvc.perform(get(ROOMS_PATH + "/{roomId}", targetRoomId)
            .header(DevLoginFilter.USER_ID_HEADER, Long.toString(memberId))
            .header(DevLoginFilter.ROLE_HEADER, role));
    }

    private void expectPopulatedRoom(
        ResultActions result, String path, boolean canSend
    ) throws Exception {
        result
            .andExpect(jsonPath(path + ".id").value(Long.toString(roomId)))
            .andExpect(jsonPath(path + ".assignedAdmin.id")
                .value(Long.toString(assignedAdminId)))
            .andExpect(jsonPath(path + ".assignedAdmin.name").value(ASSIGNED_ADMIN_NAME))
            .andExpect(jsonPath(path + ".canSend").value(canSend))
            .andExpect(jsonPath(path + ".lastMessage.id")
                .value(Long.toString(lastMessageId)))
            .andExpect(jsonPath(path + ".lastMessage.seq").value("2"))
            .andExpect(jsonPath(path + ".lastMessage.senderId")
                .value(Long.toString(ownerId)))
            .andExpect(jsonPath(path + ".lastMessage.text").value(LAST_MESSAGE_TEXT))
            .andExpect(jsonPath(path + ".lastSeq").value("2"));
    }

    private long insertMember(String role, String name) {
        String subject = UUID.randomUUID().toString();

        jdbc.update("""
            INSERT INTO members (issuer, subject, email, name, phone, role, status)
            VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE')
            """, "support-room-view-test", subject, subject + "@example.com",
            name, "010-0000-0001", role);

        return lastInsertedId();
    }

    private long insertProductionRoom(long ownerWorkspaceId) {
        jdbc.update("""
            INSERT INTO bots (workspace_id, public_id, lifecycle)
            VALUES (?, ?, 'DRAFT')
            """, ownerWorkspaceId, UUID.randomUUID().toString());
        long botId = lastInsertedId();

        jdbc.update("""
            INSERT INTO support_rooms
                (workspace_id, bot_id, type, status, last_activity_at)
            VALUES (?, ?, 'PRODUCTION', 'OPEN', UTC_TIMESTAMP(6))
            """, ownerWorkspaceId, botId);

        return lastInsertedId();
    }

    private long insertMessage(long seq, long senderId, String text) {
        jdbc.update("""
            INSERT INTO support_messages
                (room_id, sender_id, seq, client_message_id, body)
            VALUES (?, ?, ?, ?, ?)
            """, roomId, senderId, seq, UUID.randomUUID().toString(), text);

        return lastInsertedId();
    }

    private long lastInsertedId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
