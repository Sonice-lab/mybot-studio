package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.payment.refund.repository.RefundItemRepository;
import com.ragdesk.platform.payment.refund.repository.RefundItemRepository.PaymentRefundRow;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 결제 내역(C11)에서 환불 상세(C12)로 가는 링크용 조회 (#69). 결제 ID → 환불 요청 ID
// 반려·취소·철회된 요청은 제외 (지금 상태와 관계없는 옛 신청으로 연결하지 않게)
// 소유권은 확인하지 않음 → 호출하는 쪽이 이미 본인 것으로 조회한 결제 ID만 넘김
@Service
public class RefundLinkQueryService {

    private final RefundItemRepository itemRepository;

    public RefundLinkQueryService(RefundItemRepository itemRepository) {
        this.itemRepository = itemRepository;
    }

    @Transactional(readOnly = true)
    public Map<Long, Long> findRefundIdsByPaymentIds(Collection<Long> paymentIds) {
        if (paymentIds.isEmpty()) {
            return Map.of();
        }
        return itemRepository.findLatestRefundIds(paymentIds, RefundEligibilityService.CLOSED_STATUSES).stream()
            .collect(Collectors.toMap(PaymentRefundRow::getPaymentId, PaymentRefundRow::getRefundId));
    }
}
