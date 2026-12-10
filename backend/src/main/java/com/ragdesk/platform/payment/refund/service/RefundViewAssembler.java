package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.payment.refund.dto.RefundItemView;
import com.ragdesk.platform.payment.refund.dto.RefundView;
import com.ragdesk.platform.payment.refund.entity.RefundExecutionStatus;
import com.ragdesk.platform.payment.refund.entity.RefundItem;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.payment.refund.repository.RefundItemRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

// RefundRequest + 항목 → RefundView. allowedActions는 보는 사람에 따라 다름
@Component
public class RefundViewAssembler {

    public enum Viewer { CUSTOMER, ADMIN }

    private final RefundItemRepository itemRepository;

    public RefundViewAssembler(RefundItemRepository itemRepository) {
        this.itemRepository = itemRepository;
    }

    public RefundView toView(RefundRequest request, Viewer viewer) {
        List<RefundItem> items = itemRepository.findByRefundIdOrderByIdAsc(request.getId());
        long estimated = items.stream().mapToLong(RefundItem::getAmount).sum();
        Long finalAmount = request.getStatus() == RefundStatus.COMPLETED
            ? items.stream().filter(i -> i.getStatus() == RefundExecutionStatus.SUCCEEDED)
            .mapToLong(RefundItem::getAmount).sum()
            : null;

        return new RefundView(
            String.valueOf(request.getId()),
            String.valueOf(request.getBotId()),
            request.getKind(),
            request.getStatus(),
            request.getReason(),
            request.getCreatedAt(),
            estimated,
            finalAmount,
            request.getPgStartedAt(),
            false,
            items.stream().map(i -> new RefundItemView(String.valueOf(i.getId()), String.valueOf(i.getPaymentId()),
                i.getAmount(), i.getStatus())).toList(),
            allowedActions(request, viewer));
    }

    private static List<String> allowedActions(RefundRequest request, Viewer viewer) {
        List<String> actions = new ArrayList<>();
        if (viewer == Viewer.ADMIN && request.isRequested()) {
            actions.add("APPROVE");
            if (request.isRejectable()) {
                actions.add("REJECT");
            }
        }
        // 고객 취소는 승인 전 고객 신청 건만 (커밋 3에서 API 추가)
        if (viewer == Viewer.CUSTOMER && request.isRejectable()) {
            actions.add("CANCEL");
        }
        return List.copyOf(actions);
    }
}
