package com.ragdesk.platform.token.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.token.TokenTestFixture;
import com.ragdesk.platform.token.service.TokenLotRefundService.PaidLot;
import com.ragdesk.platform.token.service.TokenReservationService.ReserveResult;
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

// 환불용 묶음 계약 (#67): 유료 묶음 조회·잠금·해제가 실제 MySQL에서 맞게 동작하는지
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class TokenLotRefundServiceImplTest {

    @Autowired TokenLotRefundService refundService;
    @Autowired TokenGrantService grantService;
    @Autowired TokenReservationService reservationService;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;

    private TokenTestFixture fixture;
    private long olderPayment;
    private long newerPayment;

    @BeforeEach
    void setUp() {
        fixture = TokenTestFixture.create(jdbc);
        olderPayment = fixture.createPayment("refund-old-" + fixture.botId);
        newerPayment = fixture.createPayment("refund-new-" + fixture.botId);
        tx.executeWithoutResult(status -> grantService.grantBasic(fixture.botId));
        tx.executeWithoutResult(status -> grantService.grantPurchased(fixture.botId, olderPayment, 50));
        tx.executeWithoutResult(status -> grantService.grantPurchased(fixture.botId, newerPayment, 30));
    }

    @AfterEach
    void tearDown() {
        fixture.delete();
    }

    @Test
    void 유료_묶음만_오래된_순으로_돌려준다() {
        List<PaidLot> lots = tx.execute(status -> refundService.findPaidLots(fixture.botId));

        assertThat(lots).extracting(PaidLot::paymentId).containsExactly(olderPayment, newerPayment);
        assertThat(lots).extracting(PaidLot::initialQty).containsExactly(50, 30);
        assertThat(lots).allSatisfy(lot -> assertThat(lot.refundLocked()).isFalse());
    }

    @Test
    void 지갑이_없으면_빈_목록이다() {
        TokenTestFixture other = TokenTestFixture.create(jdbc);
        try {
            List<PaidLot> lots = tx.execute(status -> refundService.findPaidLots(other.botId));
            assertThat(lots).isEmpty();
        } finally {
            other.delete();
        }
    }

    @Test
    void 잠근_묶음은_예약에_쓰이지_않고_수량과_원장은_그대로다() {
        useUpBasicLot();
        long olderLot = lotIdOf(olderPayment);
        String walletBefore = walletState();
        int ledgerBefore = ledgerCount();

        tx.executeWithoutResult(status -> refundService.lockLot(fixture.botId, olderLot));
        ReserveResult.Reserved reserved = (ReserveResult.Reserved) reserve("q-after-lock");

        assertThat(lotOf(reserved.reservationId())).isEqualTo(lotIdOf(newerPayment)); // 오래된 묶음을 건너뜀
        assertThat(isLocked(olderLot)).isTrue();
        assertThat(walletBefore).isEqualTo("80:0"); // 잠금 전: 유료 50 + 30
        assertThat(walletState()).isEqualTo("79:1"); // 예약 1건만 반영, 잠금 자체는 수량 변화 없음
        assertThat(ledgerCount()).isEqualTo(ledgerBefore + 1); // RESERVE 1건만 늘어남
    }

    @Test
    void 해제하면_다시_예약에_쓰인다() {
        useUpBasicLot();
        long olderLot = lotIdOf(olderPayment);
        tx.executeWithoutResult(status -> refundService.lockLot(fixture.botId, olderLot));

        tx.executeWithoutResult(status -> refundService.unlockLot(fixture.botId, olderLot));
        ReserveResult.Reserved reserved = (ReserveResult.Reserved) reserve("q-after-unlock");

        assertThat(lotOf(reserved.reservationId())).isEqualTo(olderLot);
    }

    @Test
    void 두_번_잠가도_에러_없이_잠긴_상태다() {
        long olderLot = lotIdOf(olderPayment);

        tx.executeWithoutResult(status -> refundService.lockLot(fixture.botId, olderLot));
        tx.executeWithoutResult(status -> refundService.lockLot(fixture.botId, olderLot));

        assertThat(isLocked(olderLot)).isTrue();
    }

    @Test
    void 다른_챗봇의_묶음은_잠그지_않는다() {
        TokenTestFixture other = TokenTestFixture.create(jdbc);
        try {
            tx.executeWithoutResult(status -> grantService.grantBasic(other.botId));
            long olderLot = lotIdOf(olderPayment);

            assertThatThrownBy(() -> tx.executeWithoutResult(status -> refundService.lockLot(other.botId, olderLot)))
                .isInstanceOf(IllegalArgumentException.class);
            assertThat(isLocked(olderLot)).isFalse();
        } finally {
            other.delete();
        }
    }

    @Test
    void 트랜잭션_밖에서_부르면_거절한다() {
        assertThatThrownBy(() -> refundService.lockLot(fixture.botId, lotIdOf(olderPayment)))
            .isInstanceOf(IllegalTransactionStateException.class);
    }

    private ReserveResult reserve(String requestKey) {
        return tx.execute(status -> reservationService.reserve(fixture.botId, requestKey,
            fixture.knowledgeVersionId, fixture.settingId));
    }

    private long lotIdOf(long paymentId) {
        return jdbc.queryForObject("SELECT id FROM token_lots WHERE payment_id = ?", Long.class, paymentId);
    }

    private long lotOf(long reservationId) {
        return jdbc.queryForObject("SELECT lot_id FROM token_reservations WHERE id = ?", Long.class, reservationId);
    }

    private boolean isLocked(long lotId) {
        return Boolean.TRUE.equals(
            jdbc.queryForObject("SELECT refund_locked FROM token_lots WHERE id = ?", Boolean.class, lotId));
    }

    private String walletState() {
        return jdbc.queryForObject("SELECT CONCAT(available, ':', reserved) FROM token_wallets WHERE bot_id = ?",
            String.class, fixture.botId);
    }

    private int ledgerCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM token_ledger l JOIN token_wallets w ON l.wallet_id = w.id"
            + " WHERE w.bot_id = ?", Integer.class, fixture.botId);
    }

    // 기본 묶음을 모두 사용한 상태로 (유료 묶음 선택을 보려고). 지갑 합계도 같이 맞춤
    private void useUpBasicLot() {
        jdbc.update("UPDATE token_lots t JOIN token_wallets w ON t.wallet_id = w.id"
                + " SET t.used = t.used + t.available, t.available = 0 WHERE w.bot_id = ? AND t.kind = 'BASIC'",
            fixture.botId);
        jdbc.update("UPDATE token_wallets SET available = available - 100 WHERE bot_id = ?", fixture.botId);
    }

}
