package com.ragdesk.platform.token.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.token.TokenTestFixture;
import com.ragdesk.platform.token.dto.LedgerView;
import com.ragdesk.platform.token.dto.WalletView;
import com.ragdesk.platform.token.entity.TokenLedgerKind;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class TokenWalletQueryServiceTest {

    @Autowired TokenWalletQueryService queryService;
    @Autowired TokenGrantService grantService;
    @Autowired TokenReservationService reservationService;
    @Autowired ChatbotService chatbotService;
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
    void 지갑이_없으면_모두_0이고_원장은_빈_목록이다() {
        assertThat(queryService.getWallet(fixture.botId)).isEqualTo(WalletView.EMPTY);
        assertThat(queryService.getLedger(fixture.botId, null)).isEqualTo(new CursorPage<>(List.of(), null));
    }

    @Test
    void 기본과_유료를_나눠_보여주고_예약은_따로_센다() {
        long paymentId = fixture.createPayment("query-pg-" + fixture.botId);
        tx.executeWithoutResult(status -> {
            grantService.grantBasic(fixture.botId);
            grantService.grantPurchased(fixture.botId, paymentId, 50);
        });
        reserve("q-1"); // 기본 묶음에서 1개 예약

        assertThat(queryService.getWallet(fixture.botId)).isEqualTo(new WalletView(149, 1, 0, 99, 50));
    }

    @Test
    void 환불_잠긴_묶음은_사용_가능에서_빠진다() {
        long paymentId = fixture.createPayment("query-lock-pg-" + fixture.botId);
        tx.executeWithoutResult(status -> {
            grantService.grantBasic(fixture.botId);
            grantService.grantPurchased(fixture.botId, paymentId, 50);
        });
        // 환불 신청 중 (#31 구현 전이라 DB로 직접 잠금)
        jdbc.update("UPDATE token_lots SET refund_locked = TRUE WHERE payment_id = ?", paymentId);

        assertThat(queryService.getWallet(fixture.botId)).isEqualTo(new WalletView(100, 0, 50, 100, 0));
    }

    @Test
    void 원장은_최신순이고_움직인_수량을_보여준다() {
        tx.executeWithoutResult(status -> grantService.grantBasic(fixture.botId));
        long reservationId = reserve("q-confirm");
        tx.executeWithoutResult(status -> {
            chatbotService.lockBot(fixture.botId);
            reservationService.settle(reservationId, TokenReservationService.Settlement.CONFIRM);
        });

        List<LedgerView> items = queryService.getLedger(fixture.botId, null).items();

        assertThat(items).extracting(LedgerView::type)
            .containsExactly(TokenLedgerKind.CONFIRM, TokenLedgerKind.RESERVE, TokenLedgerKind.BASIC_GRANT);
        assertThat(items).extracting(LedgerView::quantity).containsExactly(1, 1, 100);
    }

    @Test
    void 커서로_30건씩_끝까지_읽는다() {
        tx.executeWithoutResult(status -> grantService.grantBasic(fixture.botId));
        for (int i = 0; i < 34; i++) {
            reserve("q-page-" + i); // 지급 1 + 예약 34 = 원장 35건
        }

        CursorPage<LedgerView> first = queryService.getLedger(fixture.botId, null);
        CursorPage<LedgerView> second = queryService.getLedger(fixture.botId, first.nextCursor());

        assertThat(first.items()).hasSize(30);
        assertThat(first.nextCursor()).isNotNull();
        assertThat(second.items()).hasSize(5);
        assertThat(second.nextCursor()).isNull();

        List<LedgerView> all = new ArrayList<>(first.items());
        all.addAll(second.items());
        assertThat(all).extracting(LedgerView::id).doesNotHaveDuplicates();
        assertThat(all.getLast().type()).isEqualTo(TokenLedgerKind.BASIC_GRANT); // 가장 오래된 것이 마지막
    }

    @Test
    void 잘못된_커서는_400이다() {
        for (String cursor : List.of("", "not-base64!", "YWJj" /* "abc" */, "MA" /* "0" */)) {
            assertThatThrownBy(() -> queryService.getLedger(fixture.botId, cursor))
                .isInstanceOfSatisfying(BusinessException.class,
                    e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.VALIDATION_FAILED));
        }
    }

    // 실제 #49 흐름처럼 트랜잭션 → lockBot → reserve
    private long reserve(String requestKey) {
        return tx.execute(status -> {
            chatbotService.lockBot(fixture.botId);
            TokenReservationService.ReserveResult result = reservationService.reserve(
                fixture.botId, requestKey, fixture.knowledgeVersionId, fixture.settingId);
            return ((TokenReservationService.ReserveResult.Reserved) result).reservationId();
        });
    }
}
