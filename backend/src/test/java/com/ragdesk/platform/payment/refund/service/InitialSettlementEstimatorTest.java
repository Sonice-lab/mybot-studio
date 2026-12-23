package com.ragdesk.platform.payment.refund.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.ragdesk.platform.payment.refund.service.InitialSettlementEstimator.Estimate;
import com.ragdesk.platform.payment.service.PaymentRefundSupport;
import com.ragdesk.platform.payment.service.PaymentRefundSupport.PaymentAmount;
import com.ragdesk.platform.token.entity.TokenLotKind;
import com.ragdesk.platform.token.service.LotSummary;
import com.ragdesk.platform.token.service.TokenWalletQueryService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

// DB 없이 계산만 확인: 충전 결제 미환불액 전액(사용분 포함), 기본 토큰 제외, 보류 조건
class InitialSettlementEstimatorTest {

    private final TokenWalletQueryService wallet = mock(TokenWalletQueryService.class);
    private final PaymentRefundSupport payments = mock(PaymentRefundSupport.class);
    private final InitialSettlementEstimator estimator = new InitialSettlementEstimator(wallet, payments);

    @Test
    void 충전_결제마다_사용한_토큰까지_전액을_더하고_기본_토큰은_뺀다() {
        given(wallet.findLotSummaries(List.of(7L))).willReturn(List.of(
            paid(7L, 100L, 500, 350, 0, false),   // 150개 사용해도 10,000원 전액
            paid(7L, 101L, 300, 0, 0, false),     // 모두 써도 9,999원 전액
            new LotSummary(7L, 1L, TokenLotKind.BASIC, null, 100, 80, 0, 20, false)));
        given(payments.findAmounts(List.of(100L, 101L))).willReturn(Map.of(
            100L, new PaymentAmount(100L, 10_000L, 0L),
            101L, new PaymentAmount(101L, 9_999L, 0L)));

        assertThat(estimator.estimate(List.of(7L))).containsEntry(7L, new Estimate(19_999L, false));
    }

    @Test
    void 일반_환불이_끝난_충전_건은_0원으로_뺀다() {
        given(wallet.findLotSummaries(List.of(7L))).willReturn(List.of(
            paid(7L, 100L, 500, 0, 0, true),      // 일반 토큰 환불 완료: 회수되어 0개, 미환불액 0원, 잠금 표시 남음
            paid(7L, 101L, 500, 200, 0, false)));
        given(payments.findAmounts(List.of(100L, 101L))).willReturn(Map.of(
            100L, new PaymentAmount(100L, 10_000L, 10_000L),
            101L, new PaymentAmount(101L, 10_000L, 0L)));

        assertThat(estimator.estimate(List.of(7L))).containsEntry(7L, new Estimate(10_000L, false));
    }

    @Test
    void 이미_일부_환불된_결제는_미환불액만_더한다() {
        given(wallet.findLotSummaries(List.of(7L))).willReturn(List.of(paid(7L, 100L, 500, 350, 0, false)));
        given(payments.findAmounts(List.of(100L)))
            .willReturn(Map.of(100L, new PaymentAmount(100L, 10_000L, 8_000L)));

        assertThat(estimator.estimate(List.of(7L))).containsEntry(7L, new Estimate(2_000L, false));
    }

    @Test
    void 예약_중인_토큰이_있으면_보류로_표시한다() {
        given(wallet.findLotSummaries(List.of(7L))).willReturn(List.of(paid(7L, 100L, 500, 340, 10, false)));
        given(payments.findAmounts(List.of(100L)))
            .willReturn(Map.of(100L, new PaymentAmount(100L, 10_000L, 0L)));

        assertThat(estimator.estimate(List.of(7L))).containsEntry(7L, new Estimate(10_000L, true));
    }

    @Test
    void 챗봇이_없으면_DB를_부르지_않는다() {
        assertThat(estimator.estimate(List.of())).isEmpty();
        verifyNoInteractions(wallet, payments);
    }

    private static LotSummary paid(long botId, long paymentId, int initialQty, int available, int reserved,
                                   boolean refundLocked) {
        return new LotSummary(botId, paymentId + 1000, TokenLotKind.PAID, paymentId, initialQty, available,
            reserved, initialQty - available - reserved, refundLocked);
    }
}
