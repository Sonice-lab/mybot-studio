package com.ragdesk.platform.token.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.token.TokenTestFixture;
import com.ragdesk.platform.token.service.TokenReservationService.ReserveResult;
import com.ragdesk.platform.token.service.TokenReservationService.Settlement;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

// #71 토큰 부족 알림 (BR-TOK-04, AC-51b): 기준마다 한 번, 충전으로 재설정, 환불 잠금 묶음 제외
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class LowBalanceAlertTest {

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
    void 열한_개에서_하나를_쓰면_부족_알림을_한_번만_보낸다() {
        leaveBasic(11);

        use("q-1"); // 10개
        use("q-2"); // 9개

        assertThat(alerts("TOKEN_LOW")).isEqualTo(1);
        assertThat(alerts("TOKEN_EMPTY")).isZero();
    }

    @Test
    void 마지막_하나를_쓰면_소진_알림만_보낸다() {
        leaveBasic(1);

        use("q-1"); // 0개

        assertThat(alerts("TOKEN_EMPTY")).isEqualTo(1);
        assertThat(alerts("TOKEN_LOW")).isZero(); // 0이면 10개 이하 알림은 따로 보내지 않음
        assertThat(flags()).isEqualTo("1:1");
    }

    @Test
    void 반환은_알림을_보내지_않는다() {
        leaveBasic(11);

        long id = reserve("q-1");
        tx.executeWithoutResult(status -> reservationService.settle(id, Settlement.RETURN));

        assertThat(alerts("TOKEN_LOW")).isZero();
    }

    @Test
    void 충전으로_기준을_넘으면_다시_알릴_수_있다() {
        leaveBasic(1);
        use("q-1"); // 소진 알림 → 두 표시 모두 켜짐

        charge(500);

        assertThat(flags()).isEqualTo("0:0");
    }

    @Test
    void 환불_잠금_묶음은_잔액에서_뺀다() {
        long paymentId = charge(500);
        jdbc.update("UPDATE token_lots SET refund_locked = TRUE WHERE payment_id = ?", paymentId); // 일반 환불 신청 중
        leaveBasic(11); // 지갑 합계는 511이지만 쓸 수 있는 건 11개

        use("q-1");

        assertThat(alerts("TOKEN_LOW")).isEqualTo(1);
    }

    // 기본 묶음을 n개만 남긴 상태로 (수량 보존식·지갑 합계 유지)
    private void leaveBasic(int n) {
        jdbc.update("UPDATE token_lots t JOIN token_wallets w ON t.wallet_id = w.id"
            + " SET t.used = 100 - ?, t.available = ? WHERE w.bot_id = ? AND t.kind = 'BASIC'", n, n, fixture.botId);
        jdbc.update("UPDATE token_wallets SET available = available - (100 - ?) WHERE bot_id = ?", n, fixture.botId);
    }

    private long reserve(String requestKey) {
        ReserveResult result = tx.execute(status -> reservationService.reserve(fixture.botId, requestKey,
            fixture.knowledgeVersionId, fixture.settingId));
        return ((ReserveResult.Reserved) result).reservationId();
    }

    private void use(String requestKey) {
        long id = reserve(requestKey);
        tx.executeWithoutResult(status -> reservationService.settle(id, Settlement.CONFIRM));
    }

    private long charge(int quantity) {
        long paymentId = fixture.createPayment("pay-low-" + UUID.randomUUID());
        tx.executeWithoutResult(status -> grantService.grantPurchased(fixture.botId, paymentId, quantity));
        return paymentId;
    }

    private int alerts(String type) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE member_id = ? AND type = ?",
            Integer.class, fixture.memberId, type);
    }

    private String flags() {
        return jdbc.queryForObject("SELECT CONCAT(low_notified, ':', zero_notified) FROM token_wallets WHERE bot_id = ?",
            String.class, fixture.botId);
    }
}
