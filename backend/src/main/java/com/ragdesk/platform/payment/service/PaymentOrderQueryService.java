package com.ragdesk.platform.payment.service;

import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import java.util.Collection;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 결제 주문 읽기 계약 (#70 탈퇴 조건 확인). 잠그지 않는 조회: 실제 탈퇴에서 잠근 뒤 다시 확인
@Service
@Transactional(readOnly = true)
public class PaymentOrderQueryService {

    private final PaymentOrderRepository orderRepository;

    public PaymentOrderQueryService(PaymentOrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    // 결과가 확정되지 않은 충전 주문 (PENDING·UNKNOWN), 주문 ID 오름차순. botIds가 비면 빈 목록
    public List<UnsettledTokenOrder> findUnsettledTokenOrders(Collection<Long> botIds) {
        if (botIds.isEmpty()) {
            return List.of();
        }
        return orderRepository.findUnsettledTokenOrders(botIds).stream()
            .map(order -> new UnsettledTokenOrder(order.getOrderId(), order.getBotId()))
            .toList();
    }

    public record UnsettledTokenOrder(long orderId, long botId) {}
}
