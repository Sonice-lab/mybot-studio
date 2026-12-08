package com.ragdesk.platform.support.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ChatMessageRollbackTest {

    @Autowired
    private ChatMessageService chatMessageService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private Fixture fixture;

    @BeforeEach
    void setUp() {
        fixture = transactionTemplate.execute(status -> {
            long customerId = insertMember("CLIENT", "상담 고객");
            long adminId = insertMember("ADMIN", "테스트 운영자");

            jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", customerId);
            long workspaceId = lastInsertedId();

            jdbc.update("""
                INSERT INTO bots (workspace_id, public_id, lifecycle)
                VALUES (?, ?, 'DRAFT')
                """, workspaceId, UUID.randomUUID().toString());
            long botId = lastInsertedId();

            jdbc.update("""
                INSERT INTO support_rooms
                    (workspace_id, bot_id, type, status, last_activity_at, next_seq)
                VALUES (?, ?, 'PRODUCTION', 'OPEN', UTC_TIMESTAMP(6), 1)
                """, workspaceId, botId);
            long roomId = lastInsertedId();

            // 다음 전송의 순번이 이미 사용 중인 상태를 만들어 DB 오류를 재현합니다.
            jdbc.update("""
                INSERT INTO support_messages
                    (room_id, sender_id, seq, client_message_id, body)
                VALUES (?, ?, 1, ?, ?)
                """, roomId, customerId, UUID.randomUUID().toString(), "기존 메시지");
            long existingMessageId = lastInsertedId();

            return new Fixture(
                customerId, adminId, workspaceId, botId, roomId, existingMessageId
            );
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
            jdbc.update(
                "DELETE FROM support_assignments WHERE room_id = ?", fixture.roomId()
            );
            jdbc.update("DELETE FROM support_rooms WHERE id = ?", fixture.roomId());
            jdbc.update("DELETE FROM bots WHERE id = ?", fixture.botId());
            jdbc.update("DELETE FROM workspaces WHERE id = ?", fixture.workspaceId());
            jdbc.update(
                "DELETE FROM members WHERE id IN (?, ?)",
                fixture.customerId(), fixture.adminId()
            );
        });
    }

    @Test
    void rollsBackFirstAssignmentWhenMessageInsertViolatesRoomSequenceConstraint() {
        Map<String, Object> roomBefore = readRoom();
        String failedMessageKey = UUID.randomUUID().toString();

        assertThatThrownBy(() -> chatMessageService.send(
            fixture.roomId(),
            new LoginUser(fixture.adminId(), Role.ADMIN),
            failedMessageKey,
            "저장이 실패할 운영자 첫 응답"
        ))
            .isInstanceOf(DataIntegrityViolationException.class)
            .hasStackTraceContaining("uk_support_messages_room_id_seq");

        Map<String, Object> roomAfter = readRoom();

        assertThat(roomAfter.get("assigned_admin_id")).isNull();
        assertThat(roomAfter.get("assigned_at")).isNull();
        assertThat(roomAfter.get("last_admin_action_at")).isNull();
        assertThat(roomAfter.get("last_activity_at"))
            .isEqualTo(roomBefore.get("last_activity_at"));
        assertThat(roomAfter.get("next_seq")).isEqualTo(1L);

        Long assignmentCount = jdbc.queryForObject("""
            SELECT COUNT(*)
            FROM support_assignments
            WHERE room_id = ?
            """, Long.class, fixture.roomId());

        assertThat(assignmentCount).isZero();
        assertThat(jdbc.queryForList("""
            SELECT id
            FROM support_messages
            WHERE room_id = ?
            """, Long.class, fixture.roomId()))
            .containsExactly(fixture.existingMessageId());
    }

    private Map<String, Object> readRoom() {
        return jdbc.queryForMap("""
            SELECT assigned_admin_id,
                   assigned_at,
                   last_admin_action_at,
                   last_activity_at,
                   next_seq
            FROM support_rooms
            WHERE id = ?
            """, fixture.roomId());
    }

    private long insertMember(String role, String name) {
        String subject = UUID.randomUUID().toString();

        jdbc.update("""
            INSERT INTO members (issuer, subject, email, name, phone, role, status)
            VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE')
            """, "support-rollback-test", subject, subject + "@example.com",
            name, "010-0000-0001", role);

        return lastInsertedId();
    }

    private long lastInsertedId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private record Fixture(
        long customerId,
        long adminId,
        long workspaceId,
        long botId,
        long roomId,
        long existingMessageId
    ) {}
}
