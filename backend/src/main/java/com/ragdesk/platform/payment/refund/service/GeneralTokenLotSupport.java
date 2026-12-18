package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.payment.refund.RefundErrorCode;
import com.ragdesk.platform.payment.refund.entity.RefundItem;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.repository.RefundItemRepository;
import com.ragdesk.platform.token.service.TokenLotRefundService;
import com.ragdesk.platform.token.service.TokenLotRefundService.PaidLot;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

// 일반 토큰 환불(#69, F-REF-004)의 묶음 찾기·잠금·해제. 모두 호출자 트랜잭션 안에서, 챗봇을 먼저 잠근 뒤 호출
// 잠금 순서: bot → (refund_request·payment) → wallet → lot
@Component
class GeneralTokenLotSupport {

    private final TokenLotRefundService tokenLotRefundService;
    private final RefundItemRepository itemRepository;

    GeneralTokenLotSupport(TokenLotRefundService tokenLotRefundService, RefundItemRepository itemRepository) {
        this.tokenLotRefundService = tokenLotRefundService;
        this.itemRepository = itemRepository;
    }

    // 충전 결제로 지급된 유료 묶음 (지갑 → 묶음 잠금 읽기라 최신 값). 지급 전이면 비어 있음
    Optional<PaidLot> findLot(long botId, long paymentId) {
        return tokenLotRefundService.findPaidLots(botId).stream()
            .filter(lot -> lot.paymentId() == paymentId)
            .findFirst();
    }

    // 신청 직후: 묶음을 잠가 예약에 쓰이지 않게 함 (BR-REF-04 "접수 즉시 대상 충전 건 잠금")
    void lock(long botId, long lotId) {
        tokenLotRefundService.lockLot(botId, lotId);
    }

    // 승인 재확인: 신청 때 잠근 묶음이 그대로 잠겨 있고 한 개도 쓰지 않았는지
    void requireStillUnused(RefundRequest request) {
        RefundItem item = onlyItem(request);
        PaidLot lot = findLot(request.getBotId(), item.getPaymentId())
            .orElseThrow(() -> new BusinessException(RefundErrorCode.REFUND_NOT_ELIGIBLE));
        if (!lot.refundLocked() || lot.used() != 0 || lot.reserved() != 0 || lot.available() != lot.initialQty()) {
            throw new BusinessException(RefundErrorCode.REFUND_NOT_ELIGIBLE);
        }
    }

    // 취소·반려·확정 실패: 묶음 잠금 해제. 챗봇 차단과는 무관
    void unlock(RefundRequest request) {
        RefundItem item = onlyItem(request);
        if (item.getLotId() != null) {
            tokenLotRefundService.unlockLot(request.getBotId(), item.getLotId());
        }
    }

    // PG 성공: 묶음 토큰 회수 (원장 RECOVER). 돈은 이미 나갔으므로 수량이 달라도 예외를 던지지 않음
    // (던지면 결과 기록이 롤백되어 PROCESSING에 머묾 → 대조 대상만 늘어남)
    void recover(RefundRequest request) {
        RefundItem item = onlyItem(request);
        if (item.getLotId() != null) {
            tokenLotRefundService.recoverLot(request.getBotId(), item.getLotId());
        }
    }

    private RefundItem onlyItem(RefundRequest request) {
        List<RefundItem> items = itemRepository.findByRefundIdOrderByIdAsc(request.getId());
        if (items.size() != 1) {
            throw new IllegalStateException("일반 토큰 환불은 결제 1건: refund " + request.getId());
        }
        return items.getFirst();
    }
}
