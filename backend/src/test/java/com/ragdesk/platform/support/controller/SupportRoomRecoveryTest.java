package com.ragdesk.platform.support.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.DevLoginFilter;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.support.service.ChatMessageService;
import com.ragdesk.platform.support.service.ChatMessageService.SendResult;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class SupportRoomRecoveryTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private ChatMessageService chatMessageService;

    private Fixture fixture;

    @BeforeEach
    void setUp() {
        fixture = transactionTemplate.execute(status -> {
            String subject = UUID.randomUUID().toString();

            jdbc.update("""
                INSERT INTO members (issuer, subject, email, name, phone, role, status)
                VALUES (?, ?, ?, '복구 테스트 고객', '010-0000-0001', 'CLIENT', 'ACTIVE')
                """, "support-recovery-test", subject, subject + "@example.com");
            long customerId = lastInsertedId();

            jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", customerId);
            long workspaceId = lastInsertedId();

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
            long roomId = lastInsertedId();

            return new Fixture(customerId, workspaceId, botId, roomId);
        });
    }

    @AfterEach
    void cleanUp() {
        if (fixture == null) {
            return;
        }

        transactionTemplate.executeWithoutResult(status -> {
            jdbc.update(
                "DELETE FROM support_messages WHERE room_id = ?", fixture.roomId()
            );
            jdbc.update("DELETE FROM support_rooms WHERE id = ?", fixture.roomId());
            jdbc.update("DELETE FROM bots WHERE id = ?", fixture.botId());
            jdbc.update("DELETE FROM workspaces WHERE id = ?", fixture.workspaceId());
            jdbc.update("DELETE FROM members WHERE id = ?", fixture.customerId());
        });
    }

    @Test
    void recoversCommittedMessagesAfterLastSeenSequenceAcrossPages() throws Exception {
        SendResult lastSeen = send("연결이 끊기기 전에 확인한 메시지");
        SendResult firstMissed = send("연결이 끊긴 뒤 저장된 첫 메시지");
        SendResult secondMissed = send("연결이 끊긴 뒤 저장된 두 번째 메시지");

        requestMessagesAfter(lastSeen.seq())
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.messages.length()").value(1))
            .andExpect(jsonPath("$.data.messages[0].id")
                .value(Long.toString(firstMissed.messageId())))
            .andExpect(jsonPath("$.data.messages[0].seq")
                .value(Long.toString(firstMissed.seq())))
            .andExpect(jsonPath("$.data.hasMore").value(true));

        requestMessagesAfter(firstMissed.seq())
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.messages.length()").value(1))
            .andExpect(jsonPath("$.data.messages[0].id")
                .value(Long.toString(secondMissed.messageId())))
            .andExpect(jsonPath("$.data.messages[0].seq")
                .value(Long.toString(secondMissed.seq())))
            .andExpect(jsonPath("$.data.hasMore").value(false));

        requestMessagesAfter(secondMissed.seq())
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.messages").isEmpty())
            .andExpect(jsonPath("$.data.hasMore").value(false));
    }

    private SendResult send(String text) {
        return chatMessageService.send(
            fixture.roomId(),
            new LoginUser(fixture.customerId(), Role.CLIENT),
            UUID.randomUUID().toString(),
            text
        );
    }

    private ResultActions requestMessagesAfter(long afterSeq) throws Exception {
        return mockMvc.perform(get(
            "/api/v1/support-rooms/{roomId}/messages", fixture.roomId()
        )
            .header(DevLoginFilter.USER_ID_HEADER, Long.toString(fixture.customerId()))
            .header(DevLoginFilter.ROLE_HEADER, "CLIENT")
            .param("afterSeq", Long.toString(afterSeq))
            .param("limit", "1"));
    }

    private long lastInsertedId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private record Fixture(long customerId, long workspaceId, long botId, long roomId) {}
}
