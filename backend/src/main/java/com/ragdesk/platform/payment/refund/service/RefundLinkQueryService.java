package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.payment.refund.repository.RefundItemRepository;
import com.ragdesk.platform.payment.refund.repository.RefundItemRepository.PaymentRefundRow;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository.BotRefundRow;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 결제 내역(C11)에서 환불 상세(C12)로 가는 링크용 조회 (#69). 결제 ID → 환불 요청 ID
// 고객 취소·판정 철회된 요청은 제외. 반려는 고객이 결과를 다시 찾아볼 수 있게 포함
// 소유권은 확인하지 않음 → 호출하는 쪽이 이미 본인 것으로 조회한 결제 ID만 넘김
@Service
public class RefundLinkQueryService {

    private static final List<RefundStatus> EXCLUDED = List.of(RefundStatus.CANCELED, RefundStatus.WITHDRAWN);

    private final RefundItemRepository itemRepository;
    private final RefundRequestRepository requestRepository;

    public RefundLinkQueryService(RefundItemRepository itemRepository, RefundRequestRepository requestRepository) {
        this.itemRepository = itemRepository;
        this.requestRepository = requestRepository;
    }

    @Transactional(readOnly = true)
    public Map<Long, Long> findRefundIdsByPaymentIds(Collection<Long> paymentIds) {
        if (paymentIds.isEmpty()) {
            return Map.of();
        }
        return itemRepository.findLatestRefundIds(paymentIds, EXCLUDED).stream()
            .collect(Collectors.toMap(PaymentRefundRow::getPaymentId, PaymentRefundRow::getRefundId));
    }

    // 챗봇 전체를 막은 환불(제작비 환불 등)의 요청 ID. 챗봇 ID → 환불 요청 ID, 막히지 않은 챗봇은 없음
    // 충전 결제는 제작비 환불을 실행할 때 항목에 추가되므로, 그 전에는 결제 ID로 찾을 수 없어 챗봇으로 찾음
    @Transactional(readOnly = true)
    public Map<Long, Long> findBlockingRefundIdsByBotIds(Collection<Long> botIds) {
        if (botIds.isEmpty()) {
            return Map.of();
        }
        return requestRepository.findBlockingRefundIds(
                botIds, RefundEligibilityService.CLOSED_STATUSES, RefundKind.GENERAL_TOKEN).stream()
            .collect(Collectors.toMap(BotRefundRow::getBotId, BotRefundRow::getRefundId));
    }
}
