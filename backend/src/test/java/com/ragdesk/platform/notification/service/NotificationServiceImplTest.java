package com.ragdesk.platform.notification.service;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// NotificationService 계약 표를 실제 DB로 확인 (인터페이스로 주입 = 다른 모듈이 쓰는 방식 그대로)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class NotificationServiceImplTest {

    private static final Instant T0 = Instant.parse("2026-12-08T03:00:00Z");
    private static final String GOOGLE = "https://accounts.google.com";
    private static final NotificationTarget JOB_1 = new NotificationTarget(NotificationTargetType.PRODUCTION_JOB, 1L);

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void sameEventKeyIsStoredOnceWithoutException() {
        Long client = insertMember("n-svc-1", Role.CLIENT, "ACTIVE");

        notificationService.recordOnce(client, "QUOTE_OFFERED:quote:15",
                NotificationType.QUOTE_OFFERED, JOB_1, "견적이 도착했습니다.");
        notificationService.recordOnce(client, "QUOTE_OFFERED:quote:15",
                NotificationType.QUOTE_OFFERED, JOB_1, "다시 불러도 1건");

        assertThat(countOf(client)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT summary FROM notifications WHERE member_id = ?",
                String.class, client)).isEqualTo("견적이 도착했습니다."); // 처음 값 유지
    }

    @Test
    void differentEventKeysAreStoredSeparately() {
        Long client = insertMember("n-svc-2", Role.CLIENT, "ACTIVE");

        notificationService.recordOnce(client, "REVISION_REQUESTED:revision:1",
                NotificationType.REVISION_REQUESTED, JOB_1, "보완 요청 1회차");
        notificationService.recordOnce(client, "REVISION_REQUESTED:revision:2",
                NotificationType.REVISION_REQUESTED, JOB_1, "보완 요청 2회차");

        assertThat(countOf(client)).isEqualTo(2);
    }

    @Test
    void storesTypeAndTargetAsNames() {
        Long client = insertMember("n-svc-3", Role.CLIENT, "ACTIVE");

        notificationService.recordOnce(client, "PAYMENT_COMPLETED:payment:42",
                NotificationType.PAYMENT_COMPLETED,
                new NotificationTarget(NotificationTargetType.PAYMENT, 42L), "결제가 완료됐습니다.");

        var row = jdbc.queryForMap("SELECT type, target_type, target_id, read_at FROM notifications WHERE member_id = ?", client);
        assertThat(row.get("type")).isEqualTo("PAYMENT_COMPLETED");
        assertThat(row.get("target_type")).isEqualTo("PAYMENT");
        assertThat(((Number) row.get("target_id")).longValue()).isEqualTo(42L);
        assertThat(row.get("read_at")).isNull();
    }

    @Test
    void activeAdminsEachGetOneAndInactiveAdminsAndClientsGetNone() {
        Long admin1 = insertMember("n-adm-1", Role.ADMIN, "ACTIVE");
        Long admin2 = insertMember("n-adm-2", Role.ADMIN, "ACTIVE");
        Long disabledAdmin = insertMember("n-adm-3", Role.ADMIN, "DISABLED");
        Long client = insertMember("n-adm-client", Role.CLIENT, "ACTIVE");

        notificationService.recordOnceForActiveAdmins("PRODUCTION_REQUESTED:job:1",
                NotificationType.PRODUCTION_REQUESTED, JOB_1, "제작 신청이 접수됐습니다.");
        notificationService.recordOnceForActiveAdmins("PRODUCTION_REQUESTED:job:1",
                NotificationType.PRODUCTION_REQUESTED, JOB_1, "중복 호출");

        assertThat(countOf(admin1)).isEqualTo(1);
        assertThat(countOf(admin2)).isEqualTo(1);
        assertThat(countOf(disabledAdmin)).isZero();
        assertThat(countOf(client)).isZero();
    }

    // INSERT IGNORE였다면 조용히 성공했을 경우들: 중복이 아닌 오류는 그대로 드러나야 함
    @Test
    void unknownMemberFailsInsteadOfBeingIgnored() {
        assertThatThrownBy(() -> notificationService.recordOnce(-1L, "QUOTE_OFFERED:quote:99",
                NotificationType.QUOTE_OFFERED, JOB_1, "없는 회원"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void summaryOver500CharsFailsInsteadOfBeingTruncated() {
        Long client = insertMember("n-svc-long", Role.CLIENT, "ACTIVE");

        assertThatThrownBy(() -> notificationService.recordOnce(client, "QUOTE_OFFERED:quote:100",
                NotificationType.QUOTE_OFFERED, JOB_1, "가".repeat(501)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED) // 이 테스트만 트랜잭션 없이 실행
    void callingOutsideTransactionFailsFast() {
        assertThatThrownBy(() -> notificationService.recordOnce(1L, "QUOTE_OFFERED:quote:1",
                NotificationType.QUOTE_OFFERED, JOB_1, "트랜잭션 밖"))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> notificationService.recordOnceForActiveAdmins("PRODUCTION_REQUESTED:job:1",
                NotificationType.PRODUCTION_REQUESTED, JOB_1, "트랜잭션 밖"))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    // 운영자·비활성 회원은 엔티티 메서드로 만들 수 없으므로 AccountServiceImplTest와 같이 SQL로 넣음
    private Long insertMember(String subject, Role role, String status) {
        jdbc.update("INSERT INTO members (created_at, updated_at, issuer, subject, email, role, status) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                Timestamp.from(T0), Timestamp.from(T0), GOOGLE, subject, "x@example.com", role.name(), status);
        return jdbc.queryForObject("SELECT id FROM members WHERE issuer = ? AND subject = ?",
                Long.class, GOOGLE, subject);
    }

    private long countOf(Long memberId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE member_id = ?", Long.class, memberId);
    }
}
