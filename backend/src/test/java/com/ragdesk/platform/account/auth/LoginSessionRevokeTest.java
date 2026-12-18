package com.ragdesk.platform.account.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.token.TokenTestFixture;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

// 탈퇴 완료 시 세션 폐기 (#70)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
@RecordApplicationEvents
class LoginSessionRevokeTest {

    @Autowired private LoginSessionService sessionService;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager entityManager;
    @Autowired private ApplicationEvents events;

    @Test
    void 현재_세션을_폐기하고_연결_정리_이벤트를_한_번_발행한다() {
        var customer = TokenTestFixture.create(jdbc);
        sessionService.start(customer.memberId);

        sessionService.revokeCurrent(customer.memberId);
        sessionService.revokeCurrent(customer.memberId); // 이미 폐기됨 → 아무것도 안 함
        entityManager.flush();

        assertThat(jdbc.queryForObject(
            "SELECT IF(revoked_at IS NULL, 'N', 'Y') FROM member_auth_sessions WHERE member_id = ?",
            String.class, customer.memberId)).isEqualTo("Y");
        assertThat(events.stream(LoginSessionInvalidatedEvent.class)
            .filter(event -> event.memberId() == customer.memberId)).hasSize(1);
    }

    @Test
    void 세션이_없으면_아무것도_하지_않는다() {
        var customer = TokenTestFixture.create(jdbc);

        sessionService.revokeCurrent(customer.memberId);

        assertThat(events.stream(LoginSessionInvalidatedEvent.class)).isEmpty();
    }
}
