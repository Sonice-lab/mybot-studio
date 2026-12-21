package com.ragdesk.platform.payment.refund.service;

// 최초 환불의 남은 유료 토큰 비례액 (BR-REF-02)
// 실행(RefundExecutionTx)과 예상 금액(InitialSettlementEstimator)이 같은 식을 쓰도록 한 곳에 둠
final class PaidTokenSettlement {

    private PaidTokenSettlement() {
    }

    // 내림(실결제액 × 남은 수량 ÷ 처음 수량), 미환불액이 상한
    static long amount(long paidAmount, long available, long initialQty, long refundableAmount) {
        return Math.min(paidAmount * available / initialQty, refundableAmount);
    }
}
