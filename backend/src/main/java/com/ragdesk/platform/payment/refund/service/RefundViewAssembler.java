package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.payment.refund.dto.RefundItemView;
import com.ragdesk.platform.payment.refund.dto.RefundView;
import com.ragdesk.platform.payment.refund.entity.RefundExecutionStatus;
import com.ragdesk.platform.payment.refund.entity.RefundItem;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.payment.refund.repository.RefundItemRepository;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.service.InitialSettlementEstimator.Estimate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

// RefundRequest + 항목 → RefundView. allowedActions는 보는 사람에 따라 다름
@Component
public class RefundViewAssembler {

    public enum Viewer { CUSTOMER, ADMIN }

    static final String IMPOSSIBLE_REASON_FOR_CUSTOMER = "제작을 진행할 수 없어 자동으로 접수된 환불입니다.";

    private final RefundItemRepository itemRepository;
    private final InitialSettlementEstimator estimator;

    public RefundViewAssembler(RefundItemRepository itemRepository, InitialSettlementEstimator estimator) {
        this.itemRepository = itemRepository;
        this.estimator = estimator;
    }

    // 상세용: 요청 1건 → 항목 조회 1번 (+ PG 실행 전 최초 환불이면 예상 계산 1번)
    public RefundView toView(RefundRequest request, Viewer viewer) {
        return build(request, itemRepository.findByRefundIdOrderByIdAsc(request.getId()),
            estimate(List.of(request)), viewer);
    }

    // 목록용: 요청 N건의 항목을 한 번에 읽어 요청별로 나눔 → 항목 조회 1번 (N+1 방지)
    public List<RefundView> toViews(List<RefundRequest> requests, Viewer viewer) {
        if (requests.isEmpty()) {
            return List.of(); // 빈 IN ()은 DB에 따라 오류 → 아예 부르지 않음
        }
        List<Long> ids = requests.stream().map(RefundRequest::getId).toList();
        Map<Long, List<RefundItem>> itemsByRefund = itemRepository.findByRefundIdInOrderByIdAsc(ids).stream()
            .collect(Collectors.groupingBy(RefundItem::getRefundId));
        Map<Long, Estimate> estimates = estimate(requests);
        return requests.stream()
            .map(r -> build(r, itemsByRefund.getOrDefault(r.getId(), List.of()), estimates, viewer))
            .toList();
    }

    // 항목 1건 (#69 재시도 응답에도 씀)
    public RefundItemView toItemView(RefundRequest request, RefundItem item, Viewer viewer) {
        boolean retryable = viewer == Viewer.ADMIN && request.isRetryable()
            && item.getStatus() == RefundExecutionStatus.FAILED;
        return new RefundItemView(String.valueOf(item.getId()), String.valueOf(item.getPaymentId()),
            item.getAmount(), item.getStatus(), retryable);
    }

    // 충전 몫이 아직 항목에 없는 요청의 챗봇만 모아 한 번에 계산
    private Map<Long, Estimate> estimate(List<RefundRequest> requests) {
        List<Long> botIds = requests.stream()
            .filter(RefundViewAssembler::awaitsSettlement)
            .map(RefundRequest::getBotId)
            .distinct()
            .toList();
        return estimator.estimate(botIds);
    }

    // 최초 환불의 충전 항목은 PG 실행 시작 트랜잭션에서 추가됨 → 그 전(신청·승인)에는 제작비 항목만 있음
    private static boolean awaitsSettlement(RefundRequest request) {
        return request.getKind() == RefundKind.INITIAL && request.getPgStartedAt() == null
            && (request.getStatus() == RefundStatus.REQUESTED || request.getStatus() == RefundStatus.APPROVED);
    }

    private RefundView build(RefundRequest request, List<RefundItem> items, Map<Long, Estimate> estimates,
                             Viewer viewer) {
        Estimate estimate = awaitsSettlement(request)
            ? estimates.getOrDefault(request.getBotId(), Estimate.NONE)
            : Estimate.NONE;
        long estimated = items.stream().mapToLong(RefundItem::getAmount).sum() + estimate.paidTokenAmount();
        // 승인됐지만 예약 중인 토큰 등으로 실행을 미루는 중 (실행은 승인 뒤에만 시도)
        boolean settlementHold = request.getStatus() == RefundStatus.APPROVED && estimate.hold();
        Long finalAmount = request.getStatus() == RefundStatus.COMPLETED
            ? items.stream().filter(i -> i.getStatus() == RefundExecutionStatus.SUCCEEDED)
            .mapToLong(RefundItem::getAmount).sum()
            : null;

        return new RefundView(
            String.valueOf(request.getId()),
            String.valueOf(request.getBotId()),
            request.getKind(),
            request.getStatus(),
            reasonFor(request, viewer),
            request.getCreatedAt(),
            estimated,
            finalAmount,
            request.getPgStartedAt(),
            settlementHold,
            items.stream().map(i -> toItemView(request, i, viewer)).toList(),
            allowedActions(request, viewer));
    }

    // 제작 불가 사유는 운영자만 보는 정보 (#80) → 고객에게는 정해진 문구로 대신함. 지연 결제 사유는 고정 문구라 그대로
    private static String reasonFor(RefundRequest request, Viewer viewer) {
        boolean impossible = request.isAutoCreated() && request.getKind() != RefundKind.LATE_PAYMENT;
        return viewer == Viewer.CUSTOMER && impossible ? IMPOSSIBLE_REASON_FOR_CUSTOMER : request.getReason();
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
