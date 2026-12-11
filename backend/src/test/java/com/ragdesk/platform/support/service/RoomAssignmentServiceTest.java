package com.ragdesk.platform.support.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.support.error.SupportErrorCode;
import com.ragdesk.platform.support.repository.SupportRoomRepository;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class RoomAssignmentServiceTest {

    @Autowired
    private RoomAssignmentService roomAssignmentService;

    @Autowired
    private SupportRoomRepository roomRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private Fixture fixture;

    @BeforeEach
    void setUp() {
        fixture = transactionTemplate.execute(status -> {
            long adminA = insertMember("ADMIN");
            long adminB = insertMember("ADMIN");
            long customerId = insertMember("CLIENT");

            jdbcTemplate.update(
                "INSERT INTO workspaces (member_id) VALUES (?)", customerId
            );
            long workspaceId = lastInsertedId();

            jdbcTemplate.update("""
                INSERT INTO bots (workspace_id, public_id, lifecycle)
                VALUES (?, ?, 'DRAFT')
                """, workspaceId, UUID.randomUUID().toString());
            long botId = lastInsertedId();

            jdbcTemplate.update("""
                INSERT INTO support_rooms
                    (workspace_id, bot_id, type, status, last_activity_at)
                VALUES (?, ?, 'PRODUCTION', 'OPEN', UTC_TIMESTAMP(6))
                """, workspaceId, botId);
            long roomId = lastInsertedId();

            return new Fixture(adminA, adminB, customerId, workspaceId, botId, roomId);
        });
    }

    @AfterEach
    void cleanUp() {
        if (fixture == null) {
            return;
        }

        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update(
                "DELETE FROM support_assignments WHERE room_id = ?", fixture.roomId()
            );
            jdbcTemplate.update("DELETE FROM support_rooms WHERE id = ?", fixture.roomId());
            jdbcTemplate.update("DELETE FROM bots WHERE id = ?", fixture.botId());
            jdbcTemplate.update("DELETE FROM workspaces WHERE id = ?", fixture.workspaceId());
            jdbcTemplate.update(
                "DELETE FROM members WHERE id IN (?, ?, ?)",
                fixture.adminA(), fixture.adminB(), fixture.customerId()
            );
        });
    }

    @Test
    void assignsAdminAndRecordsTimesOnFirstSuccessfulAction() {
        claim(fixture.adminA());

        assertAssignment(fixture.adminA());
    }

    @Test
    void rejectsAnotherAdminWithConflict() {
        claim(fixture.adminA());
        var before = readRoom();

        assertThatThrownBy(() -> claim(fixture.adminB()))
            .isInstanceOfSatisfying(BusinessException.class, this::assertAssignmentConflict);

        assertThat(readRoom()).isEqualTo(before);
        assertAssignment(fixture.adminA());
    }

    @Test
    void assignsOnlyOneAdminOnConcurrentFirstActions() throws Exception {
        var startTogether = new CyclicBarrier(2);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> claimTogether(fixture.adminA(), startTogether));
            var second = executor.submit(() -> claimTogether(fixture.adminB(), startTogether));

            boolean firstSucceeded = first.get(15, TimeUnit.SECONDS);
            boolean secondSucceeded = second.get(15, TimeUnit.SECONDS);

            assertThat(firstSucceeded).isNotEqualTo(secondSucceeded);
            assertAssignment(firstSucceeded ? fixture.adminA() : fixture.adminB());
        }
    }

    @Test
    void rollsBackAssignmentAndTimesWhenWorkFailsAfterClaim() {
        var before = readRoom();
        assertThat(before.values()).containsOnlyNulls();

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            roomAssignmentService.claimForAction(
                new LoginUser(fixture.adminA(), Role.ADMIN), fixture.roomId()
            );

            // DB에 변경을 반영한 뒤, 업무 처리 실패로 트랜잭션을 롤백합니다.
            roomRepository.flush();
            assertAssignment(fixture.adminA());

            throw new IllegalStateException("업무 처리 실패");
        })).isInstanceOf(IllegalStateException.class)
            .hasMessage("업무 처리 실패");

        assertThat(readRoom()).isEqualTo(before);
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM support_assignments WHERE room_id = ?",
            Long.class, fixture.roomId()
        )).isZero();
    }

    private void claim(long adminId) {
        transactionTemplate.executeWithoutResult(status ->
            roomAssignmentService.claimForAction(
                new LoginUser(adminId, Role.ADMIN), fixture.roomId()
            )
        );
    }

    private boolean claimTogether(long adminId, CyclicBarrier startTogether) throws Exception {
        startTogether.await(5, TimeUnit.SECONDS);

        try {
            claim(adminId);
            return true;
        } catch (BusinessException exception) {
            assertAssignmentConflict(exception);
            return false;
        }
    }

    private void assertAssignmentConflict(BusinessException exception) {
        assertThat(exception.errorCode())
            .isEqualTo(SupportErrorCode.ROOM_ASSIGNED_TO_OTHER);
        assertThat(exception.errorCode().status()).isEqualTo(HttpStatus.CONFLICT);
    }

    private Map<String, Object> readRoom() {
        return jdbcTemplate.queryForMap("""
            SELECT assigned_admin_id, assigned_at, last_admin_action_at
            FROM support_rooms
            WHERE id = ?
            """, fixture.roomId());
    }

    private void assertAssignment(long expectedAdminId) {
        var room = readRoom();
        assertThat(room.get("assigned_admin_id")).isEqualTo(expectedAdminId);
        assertThat(room.get("assigned_at")).isNotNull();
        assertThat(room.get("last_admin_action_at")).isEqualTo(room.get("assigned_at"));

        var history = jdbcTemplate.queryForList("""
            SELECT from_admin_id, to_admin_id, actor_id, created_at
            FROM support_assignments
            WHERE room_id = ?
            """, fixture.roomId());

        assertThat(history).hasSize(1);
        var firstAssignment = history.getFirst();
        assertThat(firstAssignment.get("from_admin_id")).isNull();
        assertThat(firstAssignment.get("to_admin_id")).isEqualTo(expectedAdminId);
        assertThat(firstAssignment.get("actor_id")).isEqualTo(expectedAdminId);
        assertThat(firstAssignment.get("created_at")).isEqualTo(room.get("assigned_at"));
    }

    private long insertMember(String role) {
        String subject = UUID.randomUUID().toString();

        jdbcTemplate.update("""
            INSERT INTO members (issuer, subject, email, name, phone, role, status)
            VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE')
            """, "room-assignment-test", subject, subject + "@example.com",
            "테스트 회원", "010-0000-0001", role);

        return lastInsertedId();
    }

    private long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private record Fixture(
        long adminA,
        long adminB,
        long customerId,
        long workspaceId,
        long botId,
        long roomId
    ) {}
}
