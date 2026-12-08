package com.ragdesk.platform.support.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.support.service.ChatMessageService.SendResult;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class ChatMessageLengthTest {

    @Autowired
    private ChatMessageService chatMessageService;

    @Autowired
    private JdbcTemplate jdbc;

    private long customerId;
    private long adminId;
    private long roomId;

    @BeforeEach
    void setUp() {
        customerId = insertMember("CLIENT", "상담 고객");
        adminId = insertMember("ADMIN", "테스트 운영자");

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
        roomId = lastInsertedId();
    }

    @Test
    void storesMessageWithExactlyTwoThousandCharacters() {
        String text = "가".repeat(2_000);

        SendResult result = chatMessageService.send(
            roomId,
            new LoginUser(customerId, Role.CLIENT),
            UUID.randomUUID().toString(),
            text
        );

        String storedText = jdbc.queryForObject("""
            SELECT body
            FROM support_messages
            WHERE room_id = ? AND id = ?
            """, String.class, roomId, result.messageId());

        assertThat(result.newlyCreated()).isTrue();
        assertThat(result.seq()).isEqualTo(1L);
        assertThat(storedText).isEqualTo(text);
        assertThat(messageCount()).isEqualTo(1L);
    }

    @Test
    void rejectsMessageOverTwoThousandCharactersWithoutAssigningAdmin() {
        String text = "가".repeat(2_001);

        assertThatThrownBy(() -> chatMessageService.send(
            roomId,
            new LoginUser(adminId, Role.ADMIN),
            UUID.randomUUID().toString(),
            text
        ))
            .isInstanceOfSatisfying(BusinessException.class, exception ->
                assertThat(exception.errorCode())
                    .isEqualTo(CommonErrorCode.VALIDATION_FAILED)
            );

        var room = jdbc.queryForMap("""
            SELECT assigned_admin_id, next_seq
            FROM support_rooms
            WHERE id = ?
            """, roomId);

        Long assignmentCount = jdbc.queryForObject("""
            SELECT COUNT(*)
            FROM support_assignments
            WHERE room_id = ?
            """, Long.class, roomId);

        assertThat(room.get("assigned_admin_id")).isNull();
        assertThat(room.get("next_seq")).isEqualTo(1L);
        assertThat(assignmentCount).isZero();
        assertThat(messageCount()).isZero();
    }

    private long messageCount() {
        return jdbc.queryForObject("""
            SELECT COUNT(*)
            FROM support_messages
            WHERE room_id = ?
            """, Long.class, roomId);
    }

    private long insertMember(String role, String name) {
        String subject = UUID.randomUUID().toString();

        jdbc.update("""
            INSERT INTO members (issuer, subject, email, name, phone, role, status)
            VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE')
            """, "support-length-test", subject, subject + "@example.com",
            name, "010-0000-0001", role);

        return lastInsertedId();
    }

    private long lastInsertedId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
