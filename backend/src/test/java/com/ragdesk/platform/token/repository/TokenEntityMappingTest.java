package com.ragdesk.platform.token.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.token.entity.TokenLedger;
import com.ragdesk.platform.token.entity.TokenLedgerKind;
import com.ragdesk.platform.token.entity.TokenLot;
import com.ragdesk.platform.token.entity.TokenWallet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

// 엔티티 ↔ V2 테이블 매핑(ddl-auto: validate 통과)과 중복 방지 UK 확인
// token_wallets.bot_id가 bots FK라 테스트용 회원·워크스페이스·챗봇을 SQL로 먼저 만듦 (다른 모듈 엔티티를 쓰지 않음)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class TokenEntityMappingTest {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);

    @Autowired TokenWalletRepository walletRepository;
    @Autowired TokenLotRepository lotRepository;
    @Autowired TokenLedgerRepository ledgerRepository;
    @Autowired JdbcTemplate jdbc;

    private long memberId;
    private long workspaceId;
    private long botId;

    @BeforeEach
    void setUp() {
        jdbc.update("""
                INSERT INTO members (issuer, subject, email, role, status)
                VALUES ('test', 'token-mapping-test', 'token-test@example.com', 'CLIENT', 'ACTIVE')
                """);
        memberId = jdbc.queryForObject("SELECT id FROM members WHERE subject = 'token-mapping-test'", Long.class);
        jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        workspaceId = jdbc.queryForObject("SELECT id FROM workspaces WHERE member_id = ?", Long.class, memberId);
        jdbc.update("INSERT INTO bots (workspace_id, public_id, lifecycle) VALUES (?, 'token-mapping-bot', 'ISSUED')",
            workspaceId);
        botId = jdbc.queryForObject("SELECT id FROM bots WHERE public_id = 'token-mapping-bot'", Long.class);
    }

    @AfterEach
    void tearDown() {
        // FK 역순으로 삭제
        jdbc.update("DELETE l FROM token_ledger l JOIN token_wallets w ON l.wallet_id = w.id WHERE w.bot_id = ?", botId);
        jdbc.update("DELETE t FROM token_lots t JOIN token_wallets w ON t.wallet_id = w.id WHERE w.bot_id = ?", botId);
        jdbc.update("DELETE FROM token_wallets WHERE bot_id = ?", botId);
        jdbc.update("DELETE FROM bots WHERE id = ?", botId);
        jdbc.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
        jdbc.update("DELETE FROM members WHERE id = ?", memberId);
    }

    @Test
    void walletLotAndLedgerRoundTrip() {
        TokenWallet wallet = TokenWallet.open(botId, NOW);
        wallet.deposit(100, NOW);
        wallet = walletRepository.saveAndFlush(wallet);
        TokenLot lot = lotRepository.saveAndFlush(TokenLot.basic(wallet.getId(), 100, "test-basic-key", NOW));
        TokenLedger ledger = ledgerRepository.saveAndFlush(TokenLedger.grant(
            wallet.getId(), lot.getId(), TokenLedgerKind.BASIC_GRANT, 100, "test-basic-event", NOW));

        TokenWallet savedWallet = walletRepository.findById(wallet.getId()).orElseThrow();
        assertThat(savedWallet.getAvailable()).isEqualTo(100);
        assertThat(savedWallet.getReserved()).isZero();

        TokenLot savedLot = lotRepository.findById(lot.getId()).orElseThrow();
        assertThat(savedLot.getInitialQty()).isEqualTo(100);
        assertThat(savedLot.getAvailable()).isEqualTo(100);
        assertThat(savedLot.getPaymentId()).isNull();
        assertThat(savedLot.isRefundLocked()).isFalse();

        // enum은 DB에 이름 문자열로 저장
        assertThat(jdbc.queryForObject("SELECT kind FROM token_lots WHERE id = ?", String.class, lot.getId()))
            .isEqualTo("BASIC");
        assertThat(jdbc.queryForObject("SELECT kind FROM token_ledger WHERE id = ?", String.class, ledger.getId()))
            .isEqualTo("BASIC_GRANT");
        // P1 컬럼은 매핑하지 않아도 DB 기본값으로 채워짐
        assertThat(jdbc.queryForObject("SELECT low_notified FROM token_wallets WHERE id = ?", Boolean.class,
            wallet.getId())).isFalse();
    }

    @Test
    void sameGrantKeyCannotBeSavedTwice() {
        TokenWallet wallet = walletRepository.saveAndFlush(TokenWallet.open(botId, NOW));
        lotRepository.saveAndFlush(TokenLot.basic(wallet.getId(), 100, "test-dup-key", NOW));

        assertThatThrownBy(() -> lotRepository.saveAndFlush(TokenLot.basic(wallet.getId(), 100, "test-dup-key", NOW)))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void oneWalletPerBot() {
        walletRepository.saveAndFlush(TokenWallet.open(botId, NOW));

        assertThatThrownBy(() -> walletRepository.saveAndFlush(TokenWallet.open(botId, NOW)))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void depositRejectsNonPositiveQuantity() {
        TokenWallet wallet = TokenWallet.open(botId, NOW);

        assertThatThrownBy(() -> wallet.deposit(0, NOW)).isInstanceOf(IllegalArgumentException.class);
    }

}
