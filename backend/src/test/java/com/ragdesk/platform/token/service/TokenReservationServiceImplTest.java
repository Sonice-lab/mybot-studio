package com.ragdesk.platform.token.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.ragdesk.platform.token.repository.TokenReservationRepository;
import com.ragdesk.platform.token.service.TokenReservationService.Settlement;
import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.token.TokenTestFixture;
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

// reserve 구현이 실제 MySQL에서 지갑·묶음·예약·원장을 맞게 남기는지 (Docker 필요)
// 서비스가 MANDATORY라 TransactionTemplate으로 호출자 트랜잭션을 흉내 냄
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class TokenReservationServiceImplTest {

    @Autowired TokenReservationService reservationService;
    @Autowired TokenGrantService grantService;
    @Autowired ChatbotService chatbotService;
    @Autowired TokenReservationRepository reservationRepository;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;

    private TokenTestFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = TokenTestFixture.create(jdbc);
    }

    @AfterEach
    void tearDown() {
        fixture.delete();
    }

    @Test
    void 잔액이_있으면_1개를_예약하고_원장에_남긴다() {
        tx.executeWithoutResult(status -> grantService.grantBasic(fixture.botId));
        Instant before = Instant.now();

        ReserveResult result = reserve("q-1");

        ReserveResult.Reserved reserved = (ReserveResult.Reserved) result;
        assertThat(reserved.expiresAt()).isAfterOrEqualTo(before.plus(TokenReservationServiceImpl.RESERVATION_TTL));
        assertThat(walletState()).isEqualTo("99:1");
        assertThat(jdbc.queryForObject("SELECT CONCAT(t.available, ':', t.reserved, ':', t.used) FROM token_lots t"
            + " JOIN token_wallets w ON t.wallet_id = w.id WHERE w.bot_id = ?", String.class, fixture.botId))
            .isEqualTo("99:1:0");
        assertThat(jdbc.queryForObject("SELECT status FROM token_reservations WHERE id = ?", String.class,
            reserved.reservationId())).isEqualTo("RESERVED");
        assertThat(jdbc.queryForObject("SELECT CONCAT(kind, ':', delta_available, ':', delta_reserved)"
            + " FROM token_ledger WHERE reservation_id = ?", String.class, reserved.reservationId()))
            .isEqualTo("RESERVE:-1:1");
    }

    @Test
    void 같은_요청_키로_다시_부르면_추가로_차감하지_않는다() {
        tx.executeWithoutResult(status -> grantService.grantBasic(fixture.botId));
        reserve("q-dup");

        ReserveResult again = reserve("q-dup");

        assertThat(again).isEqualTo(new ReserveResult.Duplicate(true)); // 아직 예약 중 → 409 IN_PROGRESS
        assertThat(walletState()).isEqualTo("99:1");
    }

    @Test
    void 지갑이_없으면_부족이다() {
        assertThat(reserve("q-no-wallet")).isInstanceOf(ReserveResult.Insufficient.class);
    }

    @Test
    void 가용이_0이면_부족이고_아무것도_만들지_않는다() {
        tx.executeWithoutResult(status -> grantService.grantBasic(fixture.botId));
        useUpBasicLot();

        assertThat(reserve("q-empty")).isInstanceOf(ReserveResult.Insufficient.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM token_reservations WHERE bot_id = ?", Integer.class,
            fixture.botId)).isZero();
    }

    @Test
    void 기본_묶음을_먼저_쓰고_비면_유료_묶음을_쓴다() {
        long paymentId = fixture.createPayment("reserve-pg-" + fixture.botId);
        tx.executeWithoutResult(status -> {
            grantService.grantBasic(fixture.botId);
            grantService.grantPurchased(fixture.botId, paymentId, 50);
        });

        ReserveResult.Reserved first = (ReserveResult.Reserved) reserve("q-basic");
        assertThat(lotKindOf(first.reservationId())).isEqualTo("BASIC");

        useUpBasicLot();
        ReserveResult.Reserved second = (ReserveResult.Reserved) reserve("q-paid");
        assertThat(lotKindOf(second.reservationId())).isEqualTo("PAID");
    }

    @Test
    void 트랜잭션_밖에서_부르면_거절한다() {
        assertThatThrownBy(() -> reservationService.reserve(fixture.botId, "q-no-tx", fixture.knowledgeVersionId,
            fixture.settingId)).isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void 확정하면_예약이_사용으로_바뀌고_원장에_남긴다() {
        tx.executeWithoutResult(status -> grantService.grantBasic(fixture.botId));
        long id = ((ReserveResult.Reserved) reserve("q-confirm")).reservationId();

        boolean settled = settle(id, Settlement.CONFIRM);

        assertThat(settled).isTrue();
        assertThat(walletState()).isEqualTo("99:0");
        assertThat(lotState()).isEqualTo("99:0:1");
        assertThat(jdbc.queryForObject("SELECT status FROM token_reservations WHERE id = ?", String.class, id))
            .isEqualTo("CONFIRMED");
        assertThat(ledgerOf(id, "CONFIRM")).isEqualTo("0:-1");
    }

    @Test
    void 반환하면_지갑으로_돌아가고_원장에_남긴다() {
        tx.executeWithoutResult(status -> grantService.grantBasic(fixture.botId));
        long id = ((ReserveResult.Reserved) reserve("q-return")).reservationId();

        boolean settled = settle(id, Settlement.RETURN);

        assertThat(settled).isTrue();
        assertThat(walletState()).isEqualTo("100:0");
        assertThat(lotState()).isEqualTo("100:0:0");
        assertThat(jdbc.queryForObject("SELECT status FROM token_reservations WHERE id = ?", String.class, id))
            .isEqualTo("RETURNED");
        assertThat(ledgerOf(id, "RETURN")).isEqualTo("1:-1");
    }

    @Test
    void 이미_정산된_예약은_false이고_아무것도_바꾸지_않는다() {
        tx.executeWithoutResult(status -> grantService.grantBasic(fixture.botId));
        long id = ((ReserveResult.Reserved) reserve("q-twice")).reservationId();
        settle(id, Settlement.CONFIRM);

        boolean again = settle(id, Settlement.RETURN); // 늦게 온 실패 결과

        assertThat(again).isFalse();
        assertThat(walletState()).isEqualTo("99:0");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM token_ledger WHERE reservation_id = ?", Integer.class, id))
            .isEqualTo(2); // RESERVE, CONFIRM만
    }

    @Test
    void 없는_예약은_거절한다() {
        assertThatThrownBy(() -> settle(-1L, Settlement.CONFIRM)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 정산도_트랜잭션_밖에서_부르면_거절한다() {
        assertThatThrownBy(() -> reservationService.settle(1L, Settlement.CONFIRM))
            .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void 마지막_1개를_두_질문이_동시에_예약하면_하나만_성공한다() throws Exception {
        tx.executeWithoutResult(status -> grantService.grantBasic(fixture.botId));
        leaveOnlyOneInBasicLot();

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<ReserveResult>> results = new ArrayList<>();
            for (String key : List.of("q-race-1", "q-race-2")) {
                results.add(pool.submit(() -> {
                    start.await();
                    // 계약의 호출 조건대로: 트랜잭션 → lockBot → reserve
                    return tx.execute(status -> {
                        chatbotService.lockBot(fixture.botId);
                        return reservationService.reserve(fixture.botId, key, fixture.knowledgeVersionId,
                            fixture.settingId);
                    });
                }));
            }
            start.countDown();

            List<ReserveResult> outcomes = new ArrayList<>();
            for (Future<ReserveResult> result : results) {
                outcomes.add(result.get(10, TimeUnit.SECONDS));
            }
            assertThat(outcomes).filteredOn(ReserveResult.Reserved.class::isInstance).hasSize(1);
            assertThat(outcomes).filteredOn(ReserveResult.Insufficient.class::isInstance).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(walletState()).isEqualTo("0:1");
    }

    @Test
    void 모든_동작_뒤_지갑_잔액은_원장_합계와_같다() {
        tx.executeWithoutResult(status -> grantService.grantBasic(fixture.botId));
        long confirmed = ((ReserveResult.Reserved) reserve("q-sum-1")).reservationId();
        long returned = ((ReserveResult.Reserved) reserve("q-sum-2")).reservationId();
        reserve("q-sum-3"); // 예약 중으로 남김
        settle(confirmed, Settlement.CONFIRM);
        settle(returned, Settlement.RETURN);

        String ledgerSum = jdbc.queryForObject("""
                SELECT CONCAT(SUM(l.delta_available), ':', SUM(l.delta_reserved))
                FROM token_ledger l JOIN token_wallets w ON l.wallet_id = w.id WHERE w.bot_id = ?
                """, String.class, fixture.botId);
        assertThat(ledgerSum).isEqualTo(walletState()); // 98:1 (100 - 확정 1 - 예약 중 1)
    }

    @Test
    void 먼저_읽어_둔_예약이_그_사이_정산됐으면_다시_정산하지_않는다() throws Exception {
        tx.executeWithoutResult(status -> grantService.grantBasic(fixture.botId));
        long id = ((ReserveResult.Reserved) reserve("q-stale")).reservationId();

        ExecutorService other = Executors.newSingleThreadExecutor();
        try {
            Boolean secondSettle = tx.execute(status -> {
                reservationRepository.findById(id).orElseThrow(); // A: 먼저 읽어 둠 (JPA가 기억)
                try {
                    // B: 다른 트랜잭션에서 확정하고 커밋
                    other.submit(() -> settle(id, Settlement.CONFIRM)).get(10, TimeUnit.SECONDS);
                } catch (Exception exception) {
                    throw new IllegalStateException(exception);
                }
                return reservationService.settle(id, Settlement.RETURN); // A: 늦은 반환
            });

            assertThat(secondSettle).isFalse();
        } finally {
            other.shutdownNow();
        }
        assertThat(walletState()).isEqualTo("99:0"); // 확정 한 번만 반영
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM token_ledger WHERE reservation_id = ?", Integer.class, id))
            .isEqualTo(2); // RESERVE, CONFIRM
    }

    @Test
    void 유료_묶음이_여러_개면_오래된_것부터_쓴다() {
        long olderPayment = fixture.createPayment("fifo-old-" + fixture.botId);
        long newerPayment = fixture.createPayment("fifo-new-" + fixture.botId);
        tx.executeWithoutResult(status -> grantService.grantBasic(fixture.botId));
        tx.executeWithoutResult(status -> grantService.grantPurchased(fixture.botId, olderPayment, 50));
        tx.executeWithoutResult(status -> grantService.grantPurchased(fixture.botId, newerPayment, 50));
        useUpBasicLot();

        ReserveResult.Reserved reserved = (ReserveResult.Reserved) reserve("q-fifo");

        assertThat(lotPaymentOf(reserved.reservationId())).isEqualTo(olderPayment);
    }

    @Test
    void 환불_잠긴_묶음은_건너뛰고_다음_묶음을_쓴다() {
        long paymentId = fixture.createPayment("locked-skip-" + fixture.botId);
        tx.executeWithoutResult(status -> {
            grantService.grantBasic(fixture.botId);
            grantService.grantPurchased(fixture.botId, paymentId, 50);
        });
        lockLot("BASIC");

        ReserveResult.Reserved reserved = (ReserveResult.Reserved) reserve("q-skip-locked");

        assertThat(lotKindOf(reserved.reservationId())).isEqualTo("PAID");
    }

    @Test
    void 잠긴_묶음만_남으면_지갑에_가용이_있어도_부족이다() {
        tx.executeWithoutResult(status -> grantService.grantBasic(fixture.botId));
        lockLot("BASIC");

        assertThat(reserve("q-only-locked")).isInstanceOf(ReserveResult.Insufficient.class);
        assertThat(walletState()).isEqualTo("100:0"); // 지갑 available은 잠긴 수량을 포함 (ERD 7.3)
    }

    @Test
    void 모든_동작_뒤_지갑은_묶음_합계와_같고_묶음마다_수량_보존식이_맞다() {
        long paymentId = fixture.createPayment("lot-sum-" + fixture.botId);
        tx.executeWithoutResult(status -> {
            grantService.grantBasic(fixture.botId);
            grantService.grantPurchased(fixture.botId, paymentId, 50);
        });
        assertThat(lotSum()).isEqualTo(walletState()); // 지급 직후 150:0

        long confirmed = ((ReserveResult.Reserved) reserve("q-lot-1")).reservationId();
        long returned = ((ReserveResult.Reserved) reserve("q-lot-2")).reservationId();
        reserve("q-lot-3"); // 예약 중으로 남김
        settle(confirmed, Settlement.CONFIRM);
        settle(returned, Settlement.RETURN);

        assertThat(lotSum()).isEqualTo(walletState()); // 148:1
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM token_lots t JOIN token_wallets w ON t.wallet_id = w.id
                WHERE w.bot_id = ? AND t.initial_qty <> t.available + t.reserved + t.used + t.recovered
                """, Integer.class, fixture.botId)).isZero(); // 보존식이 깨진 묶음 0개
    }


    private ReserveResult reserve(String requestKey) {
        return tx.execute(status -> reservationService.reserve(fixture.botId, requestKey,
            fixture.knowledgeVersionId, fixture.settingId));
    }

    private String walletState() {
        return jdbc.queryForObject("SELECT CONCAT(available, ':', reserved) FROM token_wallets WHERE bot_id = ?",
            String.class, fixture.botId);
    }

    private boolean settle(long reservationId, Settlement settlement) {
        return Boolean.TRUE.equals(tx.execute(status -> reservationService.settle(reservationId, settlement)));
    }

    private String lotState() {
        return jdbc.queryForObject("SELECT CONCAT(t.available, ':', t.reserved, ':', t.used) FROM token_lots t"
            + " JOIN token_wallets w ON t.wallet_id = w.id WHERE w.bot_id = ?", String.class, fixture.botId);
    }

    private String ledgerOf(long reservationId, String kind) {
        return jdbc.queryForObject("SELECT CONCAT(delta_available, ':', delta_reserved) FROM token_ledger"
            + " WHERE reservation_id = ? AND kind = ?", String.class, reservationId, kind);
    }

    private String lotKindOf(long reservationId) {
        return jdbc.queryForObject("SELECT t.kind FROM token_reservations r JOIN token_lots t ON r.lot_id = t.id"
            + " WHERE r.id = ?", String.class, reservationId);
    }

    // 기본 묶음의 남은 가용을 모두 사용한 것으로 바꿈 (수량 보존식·지갑 합계 유지)
    private void useUpBasicLot() {
        int remaining = jdbc.queryForObject("SELECT t.available FROM token_lots t JOIN token_wallets w"
            + " ON t.wallet_id = w.id WHERE w.bot_id = ? AND t.kind = 'BASIC'", Integer.class, fixture.botId);
        jdbc.update("UPDATE token_lots t JOIN token_wallets w ON t.wallet_id = w.id"
            + " SET t.used = t.used + t.available, t.available = 0 WHERE w.bot_id = ? AND t.kind = 'BASIC'", fixture.botId);
        jdbc.update("UPDATE token_wallets SET available = available - ? WHERE bot_id = ?", remaining, fixture.botId);
    }

    // 기본 100개 중 99개를 사용한 상태로 (마지막 1개 경쟁용)
    private void leaveOnlyOneInBasicLot() {
        jdbc.update("UPDATE token_lots t JOIN token_wallets w ON t.wallet_id = w.id"
            + " SET t.used = 99, t.available = 1 WHERE w.bot_id = ? AND t.kind = 'BASIC'", fixture.botId);
        jdbc.update("UPDATE token_wallets SET available = 1 WHERE bot_id = ?", fixture.botId);
    }

    // 환불 잠금 계약(커밋 3) 전이라 SQL로 잠금 상태만 만듦
    private void lockLot(String kind) {
        jdbc.update("UPDATE token_lots t JOIN token_wallets w ON t.wallet_id = w.id"
            + " SET t.refund_locked = TRUE WHERE w.bot_id = ? AND t.kind = ?", fixture.botId, kind);
    }

    private long lotPaymentOf(long reservationId) {
        return jdbc.queryForObject("SELECT t.payment_id FROM token_reservations r JOIN token_lots t ON r.lot_id = t.id"
            + " WHERE r.id = ?", Long.class, reservationId);
    }

    // 지갑 walletState()와 같은 모양(가용:예약)으로 묶음 합계
    private String lotSum() {
        return jdbc.queryForObject("""
                SELECT CONCAT(SUM(t.available), ':', SUM(t.reserved))
                FROM token_lots t JOIN token_wallets w ON t.wallet_id = w.id WHERE w.bot_id = ?
                """, String.class, fixture.botId);
    }
}
