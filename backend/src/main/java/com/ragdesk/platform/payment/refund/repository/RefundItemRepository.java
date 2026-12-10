package com.ragdesk.platform.payment.refund.repository;

import com.ragdesk.platform.payment.refund.entity.RefundItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface RefundItemRepository extends JpaRepository<RefundItem, Long> {

    List<RefundItem> findByRefundIdOrderByIdAsc(Long refundId);

    // 목록용: 여러 요청의 항목을 한 번에 (refund_id IN (…)). N+1 방지
    List<RefundItem> findByRefundIdInOrderByIdAsc(Collection<Long> refundIds);
}
