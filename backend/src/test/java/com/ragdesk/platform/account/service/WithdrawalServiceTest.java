package com.ragdesk.platform.account.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.AccountErrorCode;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.token.TokenTestFixture;
import com.ragdesk.platform.token.service.TokenGrantService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

// 회원 탈퇴 (#70 API-02-09). 테스트 트랜잭션은 끝나면 롤백
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class WithdrawalServiceTest {

    @Autowired private WithdrawalService service;
    @Autowired private ChatbotService chatbotService;
    @Autowired private TokenGrantService grantService;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager entityManager;

    private TokenTestFixture customer;
    private LoginUser client;

    @BeforeEach
    void setUp() {
        customer = TokenTestFixture.create(jdbc);
        client = new LoginUser(customer.memberId, Role.CLIENT);
        chatbotService.lockBot(customer.botId); // 지급 계약의 호출 조건
        grantService.grantBasic(customer.botId); // 기본 100개
    }

    @Test
    void 막는_조건이_없으면_바로_완료되고_챗봇_비활성과_토큰_포기가_같이_된다() {
        service.withdraw(client);
        entityManager.flush();

        assertThat(memberStatus()).isEqualTo("WITHDRAWN");
        assertThat(jdbc.queryForObject("SELECT withdrawn_at IS NOT NULL FROM members WHERE id = ?",
            Boolean.class, customer.memberId)).isTrue();
        assertThat(botLifecycle()).isEqualTo("WITHDRAWN");
        assertThat(availableTokens()).isZero();
    }

    @Test
    void 막는_조건이_남으면_신청만_기록하고_정리한_뒤_다시_요청하면_완료된다() {
        jdbc.update("UPDATE production_jobs SET status = 'GENERATING' WHERE bot_id = ?", customer.botId);

        assertThatThrownBy(() -> service.withdraw(client))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(AccountErrorCode.WITHDRAWAL_BLOCKED));
        entityManager.flush();
        assertThat(memberStatus()).isEqualTo("WITHDRAWAL_REQUESTED");
        assertThat(botLifecycle()).isEqualTo("ISSUED");
        assertThat(availableTokens()).isEqualTo(100);

        jdbc.update("UPDATE production_jobs SET status = 'COMPLETED' WHERE bot_id = ?", customer.botId);
        service.withdraw(client);
        entityManager.flush();

        assertThat(memberStatus()).isEqualTo("WITHDRAWN");
        assertThat(botLifecycle()).isEqualTo("WITHDRAWN");
    }

    @Test
    void 운영자는_탈퇴할_수_없다() {
        assertThatThrownBy(() -> service.withdraw(new LoginUser(customer.memberId, Role.ADMIN)))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));
    }

    private String memberStatus() {
        return jdbc.queryForObject("SELECT status FROM members WHERE id = ?", String.class, customer.memberId);
    }

    private String botLifecycle() {
        return jdbc.queryForObject("SELECT lifecycle FROM bots WHERE id = ?", String.class, customer.botId);
    }

    private int availableTokens() {
        return jdbc.queryForObject("""
            SELECT COALESCE(SUM(l.available), 0)
            FROM token_lots l JOIN token_wallets w ON w.id = l.wallet_id
            WHERE w.bot_id = ?
            """, Integer.class, customer.botId);
    }
}
