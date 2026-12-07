package com.ragdesk.platform.support.service;

import static org.assertj.core.api.SoftAssertions.assertSoftly;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.support.service.ChatMessageService.BeforeRoomLock;
import com.ragdesk.platform.support.service.ChatMessageService.SendResult;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Import({
    TestcontainersConfiguration.class,
    ChatMessageConcurrencyTest.BarrierConfiguration.class
})
class ChatMessageConcurrencyTest {

    @Autowired
    private ChatMessageService chatMessageService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private BeforeRoomLockBarrier beforeRoomLockBarrier;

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
        beforeRoomLockBarrier.disarm();
        if (fixture == null) {
            return;
        }

        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update(
                "DELETE FROM support_messages WHERE room_id = ?", fixture.roomId()
            );
            jdbcTemplate.update(
                "DELETE FROM support_assignments WHERE room_id = ?", fixture.roomId()
            );
            jdbcTemplate.update(
                "DELETE FROM support_rooms WHERE id = ?", fixture.roomId()
            );
            jdbcTemplate.update("DELETE FROM bots WHERE id = ?", fixture.botId());
            jdbcTemplate.update(
                "DELETE FROM workspaces WHERE id = ?", fixture.workspaceId()
            );
            jdbcTemplate.update(
                "DELETE FROM members WHERE id IN (?, ?, ?)",
                fixture.adminA(), fixture.adminB(), fixture.customerId()
            );
        });
    }

    @Test
    void rejectsSecondAdminWhenMessagesAreSentSequentially() {
        Attempt first = send(fixture.adminA(), "message-a");
        Attempt second = send(fixture.adminB(), "message-b");

        assertSingleAssignment(List.of(first, second));
    }

    @Test
    void assignsOnlyOneAdminWhenBothSendTheirFirstMessageConcurrently()
        throws Exception {
        beforeRoomLockBarrier.arm(fixture.roomId());
        var executor = Executors.newFixedThreadPool(2);

        try {
            var first = executor.submit(() -> send(fixture.adminA(), "message-a"));
            var second = executor.submit(() -> send(fixture.adminB(), "message-b"));

            assertSingleAssignment(List.of(
                first.get(15, TimeUnit.SECONDS),
                second.get(15, TimeUnit.SECONDS)
            ));
        } finally {
            executor.shutdownNow();
        }
    }

    private Attempt send(long adminId, String clientMessageId) {
        try {
            SendResult result = chatMessageService.send(
                fixture.roomId(),
                new LoginUser(adminId, Role.ADMIN),
                clientMessageId,
                "첫 상담 응답"
            );
            return new Attempt(adminId, result, null);
        } catch (RuntimeException exception) {
            return new Attempt(adminId, null, exception);
        }
    }

    private void assertSingleAssignment(List<Attempt> attempts) {
        var successes = attempts.stream().filter(attempt -> attempt.result() != null).toList();
        var failures = attempts.stream().filter(attempt -> attempt.failure() != null).toList();

        Long assignedAdminId = jdbcTemplate.queryForObject(
            "SELECT assigned_admin_id FROM support_rooms WHERE id = ?",
            Long.class, fixture.roomId()
        );
        Long assignmentCount = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM support_assignments WHERE room_id = ?",
            Long.class, fixture.roomId()
        );
        Long messageCount = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM support_messages WHERE room_id = ?",
            Long.class, fixture.roomId()
        );
        Long nextSeq = jdbcTemplate.queryForObject(
            "SELECT next_seq FROM support_rooms WHERE id = ?",
            Long.class, fixture.roomId()
        );

        assertSoftly(softly -> {
            softly.assertThat(successes).as("성공한 요청 %s", attempts).hasSize(1);
            softly.assertThat(failures).as("실패한 요청 %s", attempts).hasSize(1);
            softly.assertThat(assignmentCount).as("배정 이력 건수").isEqualTo(1L);
            softly.assertThat(messageCount).as("메시지 건수").isEqualTo(1L);
            softly.assertThat(nextSeq).as("다음 메시지 순번").isEqualTo(2L);

            if (successes.size() == 1) {
                Attempt winner = successes.getFirst();
                softly.assertThat(assignedAdminId)
                    .as("최종 담당자").isEqualTo(winner.adminId());
                softly.assertThat(winner.result().seq())
                    .as("첫 메시지 순번").isEqualTo(1L);
            }

            if (failures.size() == 1) {
                RuntimeException failure = failures.getFirst().failure();
                softly.assertThat(failure).as("패배한 요청의 예외")
                    .isInstanceOf(BusinessException.class);
                if (failure instanceof BusinessException businessException) {
                    softly.assertThat(businessException.errorCode())
                        .as("담당자 충돌 코드").isEqualTo(CommonErrorCode.INVALID_STATE);
                }
            }
        });
    }

    private long insertMember(String role) {
        String subject = UUID.randomUUID().toString();
        jdbcTemplate.update("""
            INSERT INTO members (issuer, subject, email, name, phone, role, status)
            VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE')
            """, "support-concurrency-test", subject, subject + "@example.com",
            "테스트 회원", "010-0000-0001", role);
        return lastInsertedId();
    }

    private long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private record Fixture(
        long adminA, long adminB, long customerId,
        long workspaceId, long botId, long roomId
    ) {}

    private record Attempt(long adminId, SendResult result, RuntimeException failure) {}

    @TestConfiguration(proxyBeanMethods = false)
    static class BarrierConfiguration {

        @Bean
        BeforeRoomLockBarrier beforeRoomLockBarrier() {
            return new BeforeRoomLockBarrier();
        }
    }

    static class BeforeRoomLockBarrier {

        private volatile Gate gate;

        void arm(long roomId) {
            gate = new Gate(roomId, new CyclicBarrier(2));
        }

        void disarm() {
            gate = null;
        }

        @EventListener
        public void onBeforeRoomLock(BeforeRoomLock event) {
            Gate current = gate;
            if (current == null || current.roomId() != event.roomId()) {
                return;
            }

            try {
                current.barrier().await(5, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("전송 동기화 중 인터럽트 발생", exception);
            } catch (BrokenBarrierException | TimeoutException exception) {
                throw new IllegalStateException(
                    "두 요청이 잠금 직전 지점에 모두 도달하지 못했습니다.", exception
                );
            }
        }

        private record Gate(long roomId, CyclicBarrier barrier) {}
    }
}
