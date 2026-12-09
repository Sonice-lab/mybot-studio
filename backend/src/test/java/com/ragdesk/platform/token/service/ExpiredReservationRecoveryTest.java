package com.ragdesk.platform.token.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.token.TokenTestFixture;
import com.ragdesk.platform.token.service.TokenReservationService.ReserveResult;
import com.ragdesk.platform.token.service.TokenReservationService.Settlement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

// 만료 예약 회수 (Docker 필요). 테스트 프로필은 스케줄이 꺼져 있어 직접 호출
// 만료는 SQL로 expires_at을 과거로 바꿔 만듦 (90초를 기다리지 않음)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ExpiredReservationRecoveryTest {

    @Autowired ExpiredReservationRecovery recovery;
    @Autowired TokenReservationService reservationService;
    @Autowired TokenGrantService grantService;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;

    private TokenTestFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = TokenTestFixture.create(jdbc);
        tx.executeWithoutResult(status -> grantService.grantBasic(fixture.botId));
    }

    @AfterEach
    void tearDown() {
        fixture.delete();
    }

    @Test
    void 만료된_예약은_지갑으로_돌려준다() {
        long id = reserve("exp-1");
        expire(id);

        int recovered = recovery.recoverExpired();

        assertThat(recovered).isEqualTo(1);
        assertThat(walletState()).isEqualTo("100:0");
        assertThat(statusOf(id)).isEqualTo("RETURNED");
    }

    @Test
    void 아직_만료되지_않은_예약은_그대로_둔다() {
        long id = reserve("exp-not-yet");

        assertThat(recovery.recoverExpired()).isZero();
        assertThat(statusOf(id)).isEqualTo("RESERVED");
    }

    @Test
    void 이미_확정된_예약은_회수하지_않는다() {
        long id = reserve("exp-confirmed");
        settle(id, Settlement.CONFIRM);
        expire(id);

        assertThat(recovery.recoverExpired()).isZero();
        assertThat(statusOf(id)).isEqualTo("CONFIRMED");
        assertThat(walletState()).isEqualTo("99:0");
    }

    @Test
    void 회수된_뒤_늦게_온_답변은_버린다() {
        long id = reserve("exp-late");
        expire(id);
        recovery.recoverExpired();

        boolean late = settle(id, Settlement.CONFIRM);

        assertThat(late).isFalse();
        assertThat(walletState()).isEqualTo("100:0");
    }

    private long reserve(String requestKey) {
        ReserveResult result = tx.execute(status -> reservationService.reserve(fixture.botId, requestKey,
            fixture.knowledgeVersionId, fixture.settingId));
        return ((ReserveResult.Reserved) result).reservationId();
    }

    private boolean settle(long id, Settlement settlement) {
        return Boolean.TRUE.equals(tx.execute(status -> reservationService.settle(id, settlement)));
    }

    private void expire(long id) {
        jdbc.update("UPDATE token_reservations SET expires_at = NOW(6) - INTERVAL 1 MINUTE WHERE id = ?", id);
    }

    private String statusOf(long id) {
        return jdbc.queryForObject("SELECT status FROM token_reservations WHERE id = ?", String.class, id);
    }

    private String walletState() {
        return jdbc.queryForObject("SELECT CONCAT(available, ':', reserved) FROM token_wallets WHERE bot_id = ?",
            String.class, fixture.botId);
    }
}
