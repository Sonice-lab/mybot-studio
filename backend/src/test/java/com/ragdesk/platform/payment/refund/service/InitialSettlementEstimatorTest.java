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

// DB 없이 계산만 확인: 비례 내림, 미환불액 상한, 기본 토큰 제외, 보류 조건
class InitialSettlementEstimatorTest {

    private final TokenWalletQueryService wallet = mock(TokenWalletQueryService.class);
    private final PaymentRefundSupport payments = mock(PaymentRefundSupport.class);
    private final InitialSettlementEstimator estimator = new InitialSettlementEstimator(wallet, payments);

    @Test
    void 남은_유료_토큰을_충전_건마다_비례해_내림하고_기본_토큰은_뺀다() {
        given(wallet.findLotSummaries(List.of(7L))).willReturn(List.of(
            paid(7L, 100L, 500, 350, 0, false),   // 10,000원 × 350/500 = 7,000원
            paid(7L, 101L, 300, 100, 0, false),   // 9,999원 × 100/300 = 3,333원 (내림)
            new LotSummary(7L, 1L, TokenLotKind.BASIC, null, 100, 80, 0, 20, false)));
        given(payments.findAmounts(List.of(100L, 101L))).willReturn(Map.of(
            100L, new PaymentAmount(100L, 10_000L, 0L),
            101L, new PaymentAmount(101L, 9_999L, 0L)));

        assertThat(estimator.estimate(List.of(7L))).containsEntry(7L, new Estimate(10_333L, false));
    }

    @Test
    void 이미_일부_환불된_결제는_미환불액을_넘지_않는다() {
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

        assertThat(estimator.estimate(List.of(7L))).containsEntry(7L, new Estimate(6_800L, true));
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
