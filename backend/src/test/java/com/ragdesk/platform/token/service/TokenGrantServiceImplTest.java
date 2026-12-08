package com.ragdesk.platform.token.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.token.entity.TokenLedgerKind;
import com.ragdesk.platform.token.entity.TokenLotKind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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
        jdbc.update("DELETE l FROM token_ledger l JOIN token_wallets w ON l.wallet_id = w.id WHERE w.bot_id = ?", botId);
        jdbc.update("DELETE t FROM token_lots t JOIN token_wallets w ON t.wallet_id = w.id WHERE w.bot_id = ?", botId);
        jdbc.update("DELETE FROM token_wallets WHERE bot_id = ?", botId);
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

    private long walletAvailable() {
        return jdbc.queryForObject("SELECT available FROM token_wallets WHERE bot_id = ?", Long.class, botId);
    }

    private int countFor(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table
            + " x JOIN token_wallets w ON x.wallet_id = w.id WHERE w.bot_id = ?", Integer.class, botId);
    }
}
