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
import java.util.Map;
import java.util.stream.Collectors;

// RefundRequest + 항목 → RefundView. allowedActions는 보는 사람에 따라 다름
@Component
public class RefundViewAssembler {

    public enum Viewer { CUSTOMER, ADMIN }

    private final RefundItemRepository itemRepository;

    public RefundViewAssembler(RefundItemRepository itemRepository) {
        this.itemRepository = itemRepository;
    }

    // 상세용: 요청 1건 → 항목 조회 1번
    public RefundView toView(RefundRequest request, Viewer viewer) {
        return build(request, itemRepository.findByRefundIdOrderByIdAsc(request.getId()), viewer);
    }

    // 목록용: 요청 N건의 항목을 한 번에 읽어 요청별로 나눔 → 항목 조회 1번 (N+1 방지)
    public List<RefundView> toViews(List<RefundRequest> requests, Viewer viewer) {
        if (requests.isEmpty()) {
            return List.of(); // 빈 IN ()은 DB에 따라 오류 → 아예 부르지 않음
        }
        List<Long> ids = requests.stream().map(RefundRequest::getId).toList();
        Map<Long, List<RefundItem>> itemsByRefund = itemRepository.findByRefundIdInOrderByIdAsc(ids).stream()
            .collect(Collectors.groupingBy(RefundItem::getRefundId));
        return requests.stream()
            .map(r -> build(r, itemsByRefund.getOrDefault(r.getId(), List.of()), viewer))
            .toList();
    }

    private RefundView build(RefundRequest request, List<RefundItem> items, Viewer viewer) {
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
        // 고객 취소는 승인 전 고객 신청 건만
        if (viewer == Viewer.CUSTOMER && request.isCancelable()) {
            actions.add("CANCEL");
        }
        return List.copyOf(actions);
    }
}
