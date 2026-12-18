package com.ragdesk.platform.token.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.token.TokenTestFixture;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

// 탈퇴 잔여 토큰 포기 (#70). 테스트 트랜잭션이 호출자 역할, 끝나면 롤백
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class TokenForfeitServiceTest {

    @Autowired private TokenForfeitService forfeitService;
    @Autowired private TokenGrantService grantService;
    @Autowired private TokenLotRefundService lotRefundService;
    @Autowired private ChatbotService chatbotService;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private jakarta.persistence.EntityManager entityManager;

    private TokenTestFixture customer;

    @BeforeEach
    void setUp() {
        customer = TokenTestFixture.create(jdbc);
        chatbotService.lockBot(customer.botId);
        grantService.grantBasic(customer.botId); // 기본 100개
    }

    @Test
    void 남은_토큰을_모두_포기하고_원장에_FORFEIT로_남긴다() {
        long paymentId = customer.createPayment("pay-forfeit-" + UUID.randomUUID());
        grantService.grantPurchased(customer.botId, paymentId, 50);

        int forfeited = forfeitService.forfeitAll(customer.botId);
        entityManager.flush();

        assertThat(forfeited).isEqualTo(150);
        assertThat(text("SELECT available FROM token_wallets WHERE bot_id = ?", customer.botId)).isEqualTo("0");
        assertThat(text("""
            SELECT SUM(l.delta_available) FROM token_ledger l JOIN token_wallets w ON l.wallet_id = w.id
            WHERE w.bot_id = ? AND l.kind = 'FORFEIT'
            """, customer.botId)).isEqualTo("-150");
    }

    @Test
    void 두_번_불러도_한_번만_포기한다() {
        forfeitService.forfeitAll(customer.botId);

        assertThat(forfeitService.forfeitAll(customer.botId)).isZero();
    }

    @Test
    void 환불_잠금_묶음은_건드리지_않는다() {
        long paymentId = customer.createPayment("pay-forfeit-locked-" + UUID.randomUUID());
        grantService.grantPurchased(customer.botId, paymentId, 50);
        long lotId = jdbc.queryForObject("SELECT id FROM token_lots WHERE payment_id = ?", Long.class, paymentId);
        lotRefundService.lockLot(customer.botId, lotId);

        assertThat(forfeitService.forfeitAll(customer.botId)).isEqualTo(100);
    }

    @Test
    void 지갑이_없으면_0이다() {
        jdbc.update("""
            DELETE l FROM token_ledger l JOIN token_wallets w ON l.wallet_id = w.id WHERE w.bot_id = ?
            """, customer.botId);
        jdbc.update("DELETE t FROM token_lots t JOIN token_wallets w ON t.wallet_id = w.id WHERE w.bot_id = ?",
            customer.botId);
        jdbc.update("DELETE FROM token_wallets WHERE bot_id = ?", customer.botId);
        entityManager.clear();

        assertThat(forfeitService.forfeitAll(customer.botId)).isZero();
    }

    private String text(String sql, Object... args) {
        return jdbc.queryForObject(sql, String.class, args);
    }
}
