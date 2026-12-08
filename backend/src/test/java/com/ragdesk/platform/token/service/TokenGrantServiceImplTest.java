package com.ragdesk.platform.token.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.token.entity.TokenLedgerKind;
import com.ragdesk.platform.token.entity.TokenLotKind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.ragdesk.platform.chatbot.service.ChatbotService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

// grant 구현이 실제 MySQL에서 지갑·묶음·원장을 맞게 남기는지 (Docker 필요)
// 서비스가 MANDATORY라 TransactionTemplate으로 호출자 트랜잭션을 흉내 냄
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class TokenGrantServiceImplTest {

    @Autowired TokenGrantService grantService;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;
    @Autowired ChatbotService chatbotService;

    private long memberId;
    private long workspaceId;
    private long botId;

    @BeforeEach
    void setUp() {
        jdbc.update("""
                INSERT INTO members (issuer, subject, email, role, status)
                VALUES ('test', 'token-grant-test', 'token-grant@example.com', 'CLIENT', 'ACTIVE')
                """);
        memberId = jdbc.queryForObject("SELECT id FROM members WHERE subject = 'token-grant-test'", Long.class);
        jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        workspaceId = jdbc.queryForObject("SELECT id FROM workspaces WHERE member_id = ?", Long.class, memberId);
        jdbc.update("INSERT INTO bots (workspace_id, public_id, lifecycle) VALUES (?, 'token-grant-bot', 'ISSUED')",
            workspaceId);
        botId = jdbc.queryForObject("SELECT id FROM bots WHERE public_id = 'token-grant-bot'", Long.class);
    }

    @AfterEach
    void tearDown() {
        // FK 역순: 원장 → 묶음(payment_id FK) → 지갑 → 결제 → 주문(bot_id FK) → 챗봇
        jdbc.update("DELETE l FROM token_ledger l JOIN token_wallets w ON l.wallet_id = w.id WHERE w.bot_id = ?", botId);
        jdbc.update("DELETE t FROM token_lots t JOIN token_wallets w ON t.wallet_id = w.id WHERE w.bot_id = ?", botId);
        jdbc.update("DELETE FROM token_wallets WHERE bot_id = ?", botId);
        jdbc.update("DELETE p FROM payments p JOIN payment_orders o ON p.order_id = o.id WHERE o.bot_id = ?", botId);
        jdbc.update("DELETE FROM payment_orders WHERE bot_id = ?", botId);
        jdbc.update("DELETE FROM bots WHERE id = ?", botId);
        jdbc.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
        jdbc.update("DELETE FROM members WHERE id = ?", memberId);
    }

    @Test
    void 기본_지급은_지갑을_만들고_100개와_묶음_원장을_남긴다() {
        tx.executeWithoutResult(status -> grantService.grantBasic(botId));

        assertThat(walletAvailable()).isEqualTo(100L);
        assertThat(jdbc.queryForObject("""
                SELECT kind FROM token_lots t JOIN token_wallets w ON t.wallet_id = w.id WHERE w.bot_id = ?
                """, String.class, botId)).isEqualTo(TokenLotKind.BASIC.name());
        assertThat(jdbc.queryForObject("""
                SELECT CONCAT(l.kind, ':', l.delta_available, ':', l.delta_reserved, ':', l.event_key)
                FROM token_ledger l JOIN token_wallets w ON l.wallet_id = w.id WHERE w.bot_id = ?
                """, String.class, botId))
            .isEqualTo(TokenLedgerKind.BASIC_GRANT.name() + ":100:0:" + TokenGrantServiceImpl.basicGrantKey(botId));
    }

    @Test
    void 기본_지급을_다시_불러도_추가_지급하지_않는다() {
        tx.executeWithoutResult(status -> grantService.grantBasic(botId));
        tx.executeWithoutResult(status -> grantService.grantBasic(botId));

        assertThat(walletAvailable()).isEqualTo(100L);
        assertThat(countFor("token_lots")).isEqualTo(1);
        assertThat(countFor("token_ledger")).isEqualTo(1);
    }

    @Test
    void 충전_수량이_1보다_작으면_아무것도_만들지_않는다() {
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> grantService.grantPurchased(botId, 1L, 0)))
            .isInstanceOf(IllegalArgumentException.class);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM token_wallets WHERE bot_id = ?", Integer.class, botId))
            .isZero();
    }

    @Test
    void 트랜잭션_밖에서_부르면_거절한다() {
        assertThatThrownBy(() -> grantService.grantBasic(botId))
            .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void 충전_지급은_기존_지갑에_더하고_결제별_묶음과_원장을_남긴다() {
        long paymentId = createPayment("token-grant-pg-1");
        tx.executeWithoutResult(status -> grantService.grantBasic(botId));
        tx.executeWithoutResult(status -> grantService.grantPurchased(botId, paymentId, 50));

        assertThat(walletAvailable()).isEqualTo(150L);
        assertThat(countFor("token_lots")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT CONCAT(kind, ':', initial_qty, ':', available) FROM token_lots"
            + " WHERE payment_id = ?", String.class, paymentId))
            .isEqualTo(TokenLotKind.PAID.name() + ":50:50");
        assertThat(jdbc.queryForObject("SELECT CONCAT(kind, ':', delta_available) FROM token_ledger"
            + " WHERE event_key = ?", String.class, TokenGrantServiceImpl.purchasedGrantKey(paymentId)))
            .isEqualTo(TokenLedgerKind.PURCHASE_GRANT.name() + ":50");
    }

    @Test
    void 같은_결제로_다시_불러도_한_번만_지급한다() {
        long paymentId = createPayment("token-grant-pg-2");
        tx.executeWithoutResult(status -> grantService.grantPurchased(botId, paymentId, 50));
        tx.executeWithoutResult(status -> grantService.grantPurchased(botId, paymentId, 50));

        assertThat(walletAvailable()).isEqualTo(50L);
        assertThat(countFor("token_lots")).isEqualTo(1);
        assertThat(countFor("token_ledger")).isEqualTo(1);
    }

    @Test
    void 챗봇을_잠그고_동시에_기본_지급해도_한_번만_지급한다() throws Exception {
        int threads = 2;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    // 계약의 호출 조건대로: 트랜잭션 → lockBot → grant
                    tx.executeWithoutResult(status -> {
                        chatbotService.lockBot(botId);
                        grantService.grantBasic(botId);
                    });
                    return null;
                }));
            }
            start.countDown(); // 두 스레드를 동시에 출발
            for (Future<?> result : results) {
                result.get(10, TimeUnit.SECONDS); // 예외가 있으면 여기서 테스트 실패
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(walletAvailable()).isEqualTo(100L);
        assertThat(countFor("token_lots")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM token_wallets WHERE bot_id = ?", Integer.class, botId))
            .isEqualTo(1);
    }

    // 충전 결제 1건 (결제 모듈 엔티티를 쓰지 않고 SQL로). 값은 FK·NOT NULL을 채우기 위한 테스트용
    private long createPayment(String pgPaymentId) {
        jdbc.update("""
                INSERT INTO payment_orders
                    (bot_id, kind, amount, pg_payment_id, status, expires_at, token_quantity, product_name)
                VALUES (?, 'TOKEN', 5000, ?, 'PAID', CURRENT_TIMESTAMP(6), 50, '테스트 토큰 50개')
                """, botId, pgPaymentId);
        long orderId = jdbc.queryForObject("SELECT id FROM payment_orders WHERE pg_payment_id = ?", Long.class,
            pgPaymentId);
        jdbc.update("INSERT INTO payments (order_id, amount, paid_at, status) VALUES (?, 5000, CURRENT_TIMESTAMP(6), 'PAID')",
            orderId);
        return jdbc.queryForObject("SELECT id FROM payments WHERE order_id = ?", Long.class, orderId);
    }

    private long walletAvailable() {
        return jdbc.queryForObject("SELECT available FROM token_wallets WHERE bot_id = ?", Long.class, botId);
    }

    private int countFor(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table
            + " x JOIN token_wallets w ON x.wallet_id = w.id WHERE w.bot_id = ?", Integer.class, botId);
    }
}
