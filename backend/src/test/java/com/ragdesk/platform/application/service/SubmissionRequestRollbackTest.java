package com.ragdesk.platform.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class SubmissionRequestRollbackTest {

    @Autowired
    private SubmissionFacade submissionFacade;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoSpyBean
    private NotificationService notificationService;

    private TransactionTemplate transaction;
    private Long customerId;
    private Long adminId;
    private Long workspaceId;
    private Long botId;
    private Long roomId;
    private Long jobId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {
            customerId = insertMember(Role.CLIENT);
            adminId = insertMember(Role.ADMIN);

            jdbcTemplate.update(
                "INSERT INTO workspaces (member_id) VALUES (?)", customerId);
            workspaceId = lastInsertedId();
            botId = chatbotService.createCandidateBot(workspaceId);

            jdbcTemplate.update("""
                INSERT INTO support_rooms (
                    workspace_id, bot_id, type, status, last_activity_at
                )
                VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))
                """, workspaceId, botId);
            roomId = lastInsertedId();

            jdbcTemplate.update("""
                INSERT INTO production_jobs (
                    room_id, bot_id, kind, status, open_slot
                )
                VALUES (?, ?, 'INITIAL', 'CONSULTING', 1)
                """, roomId, botId);
            jobId = lastInsertedId();
        });
    }

    @AfterEach
    void cleanUp() {
        transaction.executeWithoutResult(status -> {
            jdbcTemplate.update("""
                DELETE FROM notifications
                WHERE target_type = 'PRODUCTION_JOB' AND target_id = ?
                """, jobId);
            jdbcTemplate.update("DELETE FROM work_events WHERE job_id = ?", jobId);
            jdbcTemplate.update("DELETE FROM support_assignments WHERE room_id = ?", roomId);
            jdbcTemplate.update("DELETE FROM production_jobs WHERE id = ?", jobId);
            jdbcTemplate.update("DELETE FROM support_rooms WHERE id = ?", roomId);
            jdbcTemplate.update("DELETE FROM bots WHERE id = ?", botId);
            jdbcTemplate.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
            jdbcTemplate.update(
                "DELETE FROM members WHERE id IN (?, ?)", customerId, adminId);
        });
    }

    @Test
    void 고객_알림_저장_직후_실패하면_제출_요청과_최초_담당자_배정을_함께_롤백한다() {
        IllegalStateException failure =
            new IllegalStateException("자료 제출 요청 알림 저장 직후 실패");

        String eventKey = "SUBMISSION_REQUESTED:job:" + jobId;
        NotificationTarget target =
            new NotificationTarget(NotificationTargetType.PRODUCTION_JOB, jobId);
        NotificationService notificationSpy =
            AopTestUtils.getUltimateTargetObject(notificationService);

        doAnswer(invocation -> {
            invocation.callRealMethod();

            // 변경된 엔티티를 DB에 반영한 뒤 같은 트랜잭션에서 확인한다.
            entityManager.flush();

            assertThat(readJobStatus()).isEqualTo("SUBMISSION_REQUIRED");
            assertThat(readAssignedAdminId()).isEqualTo(adminId);
            assertThat(countAssignmentHistory()).isEqualTo(1L);
            assertThat(countSubmissionRequestEvents()).isEqualTo(1L);
            assertThat(countSubmissionRequestNotifications()).isEqualTo(1L);

            throw failure;
        }).when(notificationSpy).recordOnce(
            customerId,
            eventKey,
            NotificationType.SUBMISSION_REQUESTED,
            target,
            "제작에 필요한 자료를 제출해 주세요."
        );

        LoginUser admin = new LoginUser(adminId, Role.ADMIN);

        assertThatThrownBy(() -> submissionFacade.requestSubmission(admin, jobId))
            .isSameAs(failure);

        assertThat(readJobStatus())
            .as("롤백 후 제작 작업 상태")
            .isEqualTo("CONSULTING");
        assertThat(readAssignedAdminId())
            .as("롤백 후 상담방 담당자")
            .isNull();
        assertThat(countAssignmentHistory())
            .as("롤백 후 신규 담당자 배정 이력")
            .isZero();
        assertThat(countSubmissionRequestEvents())
            .as("롤백 후 자료 제출 요청 업무 이력")
            .isZero();
        assertThat(countSubmissionRequestNotifications())
            .as("롤백 후 자료 제출 요청 고객 알림")
            .isZero();
    }

    private String readJobStatus() {
        return jdbcTemplate.queryForObject(
            "SELECT status FROM production_jobs WHERE id = ?",
            String.class, jobId);
    }

    private Long readAssignedAdminId() {
        return jdbcTemplate.queryForObject(
            "SELECT assigned_admin_id FROM support_rooms WHERE id = ?",
            Long.class, roomId);
    }

    private Long countAssignmentHistory() {
        return jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM support_assignments WHERE room_id = ?",
            Long.class, roomId);
    }

    private Long countSubmissionRequestEvents() {
        return jdbcTemplate.queryForObject("""
            SELECT COUNT(*)
            FROM work_events
            WHERE job_id = ? AND type = 'SUBMISSION_REQUESTED'
            """, Long.class, jobId);
    }

    private Long countSubmissionRequestNotifications() {
        return jdbcTemplate.queryForObject("""
            SELECT COUNT(*)
            FROM notifications
            WHERE member_id = ?
              AND target_type = 'PRODUCTION_JOB'
              AND target_id = ?
              AND type = 'SUBMISSION_REQUESTED'
            """, Long.class, customerId, jobId);
    }

    private Long insertMember(Role role) {
        String subject = UUID.randomUUID().toString();

        jdbcTemplate.update("""
            INSERT INTO members (issuer, subject, email, role, status)
            VALUES (?, ?, ?, ?, 'ACTIVE')
            """,
            "https://accounts.google.com",
            subject,
            subject + "@example.com",
            role.name());

        return lastInsertedId();
    }

    private Long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
