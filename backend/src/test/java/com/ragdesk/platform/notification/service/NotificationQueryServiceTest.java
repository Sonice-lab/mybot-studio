package com.ragdesk.platform.notification.service;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.notification.dto.NotificationListView;
import com.ragdesk.platform.notification.dto.NotificationView;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 목록·미확인 수·확인 처리 규칙(BR-NOT-01)을 실제 DB로 확인
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class NotificationQueryServiceTest {

    private static final Instant T0 = Instant.parse("2026-12-08T03:00:00Z");
    private static final String GOOGLE = "https://accounts.google.com";

    @Autowired
    private NotificationQueryService queryService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void listShowsOnlyOwnNotificationsNewestFirstWithUnreadCount() {
        LoginUser a = activeClient("n-q-a");
        LoginUser b = activeClient("n-q-b");
        insertNotification(a.id(), "k1", T0, null);
        insertNotification(a.id(), "k2", T0.plusSeconds(1), T0.plusSeconds(5));
        insertNotification(b.id(), "k3", T0, null);

        NotificationListView result = queryService.list(a, null, null);

        assertThat(result.items()).extracting(NotificationView::message).containsExactly("k2", "k1");
        assertThat(result.unreadCount()).isEqualTo(1);
        assertThat(result.nextCursor()).isNull();
    }

    @Test
    void cursorWalksAllPagesWithoutGapsOrDuplicates() {
        LoginUser user = activeClient("n-q-page");
        // 같은 createdAt 2건 포함: 동률이면 id로 이어지는지 확인
        insertNotification(user.id(), "m1", T0, null);
        insertNotification(user.id(), "m2", T0.plusSeconds(1), null);
        insertNotification(user.id(), "m3", T0.plusSeconds(1), null);
        insertNotification(user.id(), "m4", T0.plusSeconds(2), null);
        insertNotification(user.id(), "m5", T0.plusSeconds(3), null);

        NotificationListView p1 = queryService.list(user, null, 2);
        NotificationListView p2 = queryService.list(user, p1.nextCursor(), 2);
        NotificationListView p3 = queryService.list(user, p2.nextCursor(), 2);

        assertThat(p1.items()).extracting(NotificationView::message).containsExactly("m5", "m4");
        assertThat(p2.items()).extracting(NotificationView::message).containsExactly("m3", "m2");
        assertThat(p3.items()).extracting(NotificationView::message).containsExactly("m1");
        assertThat(p1.nextCursor()).isNotNull();
        assertThat(p2.nextCursor()).isNotNull();
        assertThat(p3.nextCursor()).isNull();
    }

    @Test
    void listDoesNotMarkAnythingRead() {
        LoginUser user = activeClient("n-q-get");
        insertNotification(user.id(), "g1", T0, null);

        queryService.list(user, null, null);
        queryService.unreadCount(user);

        assertThat(queryService.unreadCount(user)).isEqualTo(1);
    }

    @Test
    void invalidCursorOrLimitIsValidationFailed() {
        LoginUser user = activeClient("n-q-bad");

        expectCode(() -> queryService.list(user, "not-a-cursor", null), CommonErrorCode.VALIDATION_FAILED);
        expectCode(() -> queryService.list(user, null, 0), CommonErrorCode.VALIDATION_FAILED);
        expectCode(() -> queryService.list(user, null, 101), CommonErrorCode.VALIDATION_FAILED);
    }

    @Test
    void acknowledgeMarksOnlyOwnUnreadAndIgnoresOthers() {
        LoginUser a = activeClient("n-ack-a");
        LoginUser b = activeClient("n-ack-b");
        Long mine = insertNotification(a.id(), "a1", T0, null);
        Long others = insertNotification(b.id(), "b1", T0, null);

        queryService.acknowledge(a, List.of(mine, others));

        assertThat(readAt(mine)).isNotNull();
        assertThat(readAt(others)).isNull(); // 다른 회원 알림은 조용히 무시
    }

    @Test
    void acknowledgeKeepsFirstReadAt() {
        LoginUser user = activeClient("n-ack-first");
        Long id = insertNotification(user.id(), "f1", T0, T0.plusSeconds(10));

        queryService.acknowledge(user, List.of(id));

        assertThat(readAt(id)).isEqualTo(Timestamp.from(T0.plusSeconds(10)));
    }

    @Test
    void inactiveMemberIsForbidden() {
        LoginUser disabled = new LoginUser(insertMember("n-q-dis", "DISABLED"), Role.CLIENT);

        expectCode(() -> queryService.unreadCount(disabled), CommonErrorCode.FORBIDDEN);
    }

    // ---- 준비 ----

    private LoginUser activeClient(String subject) {
        return new LoginUser(insertMember(subject, "ACTIVE"), Role.CLIENT);
    }

    // ACTIVE 고객은 워크스페이스·필수정보가 필요하지만 알림 API는 requireActiveMember만 확인하므로 회원 행만 넣음
    private Long insertMember(String subject, String status) {
        jdbc.update("INSERT INTO members (created_at, updated_at, issuer, subject, email, name, phone, role, status) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                Timestamp.from(T0), Timestamp.from(T0), GOOGLE, subject, "x@example.com",
                "테스트", "010-0000-0000", Role.CLIENT.name(), status);
        return jdbc.queryForObject("SELECT id FROM members WHERE issuer = ? AND subject = ?",
                Long.class, GOOGLE, subject);
    }

    // message로 구분하려고 summary에 eventKey를 그대로 넣음
    private Long insertNotification(Long memberId, String eventKey, Instant createdAt, Instant readAt) {
        jdbc.update("INSERT INTO notifications (created_at, updated_at, member_id, event_key, type, target_type, "
                        + "target_id, read_at, summary) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                Timestamp.from(createdAt), Timestamp.from(createdAt), memberId, eventKey,
                NotificationType.QUOTE_OFFERED.name(), NotificationTargetType.QUOTE.name(), 1L,
                readAt == null ? null : Timestamp.from(readAt), eventKey);
        return jdbc.queryForObject("SELECT id FROM notifications WHERE member_id = ? AND event_key = ?",
                Long.class, memberId, eventKey);
    }

    private Timestamp readAt(Long id) {
        return jdbc.queryForObject("SELECT read_at FROM notifications WHERE id = ?", Timestamp.class, id);
    }

    private void expectCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, CommonErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(code));
    }
}
