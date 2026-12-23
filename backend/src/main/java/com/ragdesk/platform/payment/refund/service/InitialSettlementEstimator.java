package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.payment.service.PaymentRefundSupport;
import com.ragdesk.platform.payment.service.PaymentRefundSupport.PaymentAmount;
import com.ragdesk.platform.token.entity.TokenLotKind;
import com.ragdesk.platform.token.service.LotSummary;
import com.ragdesk.platform.token.service.TokenWalletQueryService;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

// PG 실행 전 최초 환불의 예상 금액 중 충전 몫 (#69): 충전 결제마다 미환불액 전액. 잠그지 않는 조회 → 화면 표시용, 실행 때 잠근 뒤 다시 계산
// hold: 예약 중이거나 환불 잠금인 묶음이 있어 지금은 실행을 건너뜀 (RefundExecutionTx.settlePaidTokens와 같은 조건)
@Component
public class InitialSettlementEstimator {

    private final TokenWalletQueryService tokenWalletQueryService;
    private final PaymentRefundSupport paymentRefundSupport;

    public InitialSettlementEstimator(TokenWalletQueryService tokenWalletQueryService,
                                      PaymentRefundSupport paymentRefundSupport) {
        this.tokenWalletQueryService = tokenWalletQueryService;
        this.paymentRefundSupport = paymentRefundSupport;
    }

    // 챗봇 여러 개를 묶음 조회 1번 + 결제 조회 1번으로 계산 (목록 N+1 방지)
    public Map<Long, Estimate> estimate(Collection<Long> botIds) {
        if (botIds.isEmpty()) {
            return Map.of();
        }
        List<LotSummary> paidLots = tokenWalletQueryService.findLotSummaries(botIds).stream()
            .filter(lot -> lot.kind() == TokenLotKind.PAID && lot.paymentId() != null)
            .toList();
        Map<Long, PaymentAmount> amounts = paymentRefundSupport.findAmounts(
            paidLots.stream().map(LotSummary::paymentId).distinct().toList());

        Map<Long, Estimate> result = new HashMap<>();
        for (LotSummary lot : paidLots) {
            PaymentAmount payment = amounts.get(lot.paymentId());
            long amount = payment == null ? 0 : payment.refundableAmount(); // 사용한 토큰 포함 전액
            if (payment != null && amount == 0 && lot.reserved() == 0) {
                continue; // 일반 환불이 끝난 건: 잠금 표시가 남아 있어도 보류가 아님 (실행과 같은 순서)
            }
            boolean hold = lot.reserved() > 0 || lot.refundLocked();
            result.merge(lot.botId(), new Estimate(amount, hold), Estimate::plus);
        }
        return result;
    }

    public record Estimate(long paidTokenAmount, boolean hold) {

        public static final Estimate NONE = new Estimate(0, false);

        Estimate plus(Estimate other) {
            return new Estimate(paidTokenAmount + other.paidTokenAmount, hold || other.hold);
        }
    }
}
