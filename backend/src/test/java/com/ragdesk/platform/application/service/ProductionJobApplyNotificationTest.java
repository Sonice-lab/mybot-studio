package com.ragdesk.platform.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.application.error.ApplicationErrorCode;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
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
class ProductionJobApplyNotificationTest {

    @Autowired
    private ProductionJobService productionJobService;

    @MockitoSpyBean
    private NotificationService notificationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transaction;
    private Long customerId;
    private Long workspaceId;
    private Long firstAdminId;
    private Long secondAdminId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {
            customerId = insertActiveMember(Role.CLIENT);

            jdbcTemplate.update(
                "INSERT INTO workspaces (member_id) VALUES (?)",
                customerId);
            workspaceId = lastInsertedId();

            firstAdminId = insertActiveMember(Role.ADMIN);
            secondAdminId = insertActiveMember(Role.ADMIN);
        });
    }

    @AfterEach
    void cleanUp() {
        transaction.executeWithoutResult(status -> {
            jdbcTemplate.update("""
                DELETE notification
                FROM notifications notification
                JOIN production_jobs job ON job.id = notification.target_id
                JOIN support_rooms room ON room.id = job.room_id
                WHERE room.workspace_id = ?
                  AND notification.target_type = 'PRODUCTION_JOB'
                  AND notification.type = 'PRODUCTION_REQUESTED'
                """, workspaceId);

            jdbcTemplate.update("""
                DELETE event
                FROM work_events event
                JOIN production_jobs job ON job.id = event.job_id
                JOIN support_rooms room ON room.id = job.room_id
                WHERE room.workspace_id = ?
                """, workspaceId);

            jdbcTemplate.update("""
                DELETE job
                FROM production_jobs job
                JOIN support_rooms room ON room.id = job.room_id
                WHERE room.workspace_id = ?
                """, workspaceId);

            jdbcTemplate.update(
                "DELETE FROM support_rooms WHERE workspace_id = ?", workspaceId);
            jdbcTemplate.update(
                "DELETE FROM bots WHERE workspace_id = ?", workspaceId);
            jdbcTemplate.update(
                "DELETE FROM workspaces WHERE id = ?", workspaceId);
            jdbcTemplate.update(
                "DELETE FROM members WHERE id IN (?, ?, ?)",
                customerId, firstAdminId, secondAdminId);
        });
    }

    @Test
    void 제작_신청이_성공하면_활성_운영자별로_알림을_한_건씩_저장한다() {
        Long jobId = Long.valueOf(productionJobService.apply(customer()).id());

        assertThat(findNotificationRecipientIds(jobId))
            .containsExactlyInAnyOrder(firstAdminId, secondAdminId);
    }

    @Test
    void 중복_신청은_제작_작업이나_운영자_알림을_추가하지_않는다() {
        Long jobId = Long.valueOf(productionJobService.apply(customer()).id());

        assertThatThrownBy(() -> productionJobService.apply(customer()))
            .isInstanceOfSatisfying(BusinessException.class, exception ->
                assertThat(exception.errorCode())
                    .isEqualTo(ApplicationErrorCode.INITIAL_JOB_EXISTS));

        assertThat(countWorkspaceJobs()).isEqualTo(1L);
        assertThat(findNotificationRecipientIds(jobId))
            .containsExactlyInAnyOrder(firstAdminId, secondAdminId);
    }

    @Test
    void 알림_처리_중_실패하면_신청_데이터와_저장된_알림을_함께_롤백한다() {
        AtomicReference<Long> attemptedJobId = new AtomicReference<>();
        IllegalStateException notificationFailure =
            new IllegalStateException("운영자 알림 처리 실패");

        // Mockito 설정 시 트랜잭션 프록시 내부의 스파이에 접근한다.
        NotificationService notificationSpy =
            AopTestUtils.getUltimateTargetObject(notificationService);

        doAnswer(invocation -> {
            NotificationTarget target = invocation.getArgument(2);
            attemptedJobId.set(target.id());

            invocation.callRealMethod();

            // 실제 알림 INSERT를 확인한 뒤 실패시킨다.
            assertThat(findNotificationRecipientIds(target.id()))
                .containsExactlyInAnyOrder(firstAdminId, secondAdminId);

            throw notificationFailure;
        }).when(notificationSpy).recordOnceForActiveAdmins(
            anyString(),
            eq(NotificationType.PRODUCTION_REQUESTED),
            argThat(target ->
                target != null && target.type() == NotificationTargetType.PRODUCTION_JOB),
            anyString());

        assertThatThrownBy(() -> productionJobService.apply(customer()))
            .isSameAs(notificationFailure);

        Long jobId = attemptedJobId.get();
        assertThat(jobId).isNotNull();

        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM bots WHERE workspace_id = ?",
            Long.class, workspaceId)).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM support_rooms WHERE workspace_id = ?",
            Long.class, workspaceId)).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM production_jobs WHERE id = ?",
            Long.class, jobId)).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM work_events WHERE job_id = ?",
            Long.class, jobId)).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM notifications WHERE event_key = ?",
            Long.class, "job-applied:" + jobId)).isZero();
    }

    private LoginUser customer() {
        return new LoginUser(customerId, Role.CLIENT);
    }

    private List<Long> findNotificationRecipientIds(Long jobId) {
        return jdbcTemplate.queryForList("""
            SELECT member_id
            FROM notifications
            WHERE event_key = ?
              AND type = 'PRODUCTION_REQUESTED'
              AND target_type = 'PRODUCTION_JOB'
              AND target_id = ?
              AND member_id IN (?, ?)
            """, Long.class, "job-applied:" + jobId, jobId,
            firstAdminId, secondAdminId);
    }

    private Long countWorkspaceJobs() {
        return jdbcTemplate.queryForObject("""
            SELECT COUNT(*)
            FROM production_jobs job
            JOIN support_rooms room ON room.id = job.room_id
            WHERE room.workspace_id = ?
            """, Long.class, workspaceId);
    }

    private Long insertActiveMember(Role role) {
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
