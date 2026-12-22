package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.payment.refund.entity.RefundExecutionStatus;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.payment.refund.repository.RefundItemRepository;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

// 자동 환불 대조 (#69): ① 결과 계산이 빠진 요청 정리(PG 없이) ② 불명·멈춘 항목 대조. 한 건이 실패해도 나머지는 계속
// 트랜잭션 없이 호출: 건마다 자기 트랜잭션을 씀
@Component
public class RefundReconcileRunner {

    // 스케줄 스레드 1개를 다른 스케줄과 같이 씀: PG 조회 제한 60초 × 5건 ≈ 5분 (대조 주기와 같음)
    static final int BATCH_SIZE = 5;
    // 결과 계산 정리는 DB만 씀
    static final int COMPLETION_BATCH_SIZE = 20;
    private static final Logger log = LoggerFactory.getLogger(RefundReconcileRunner.class);

    private final RefundItemRepository itemRepository;
    private final RefundRequestRepository requestRepository;
    private final RefundExecutionTx executionTx;
    private final RefundReconcileFacade facade;
    private final ObjectProvider<PaymentGateway> gatewayProvider;
    private final Clock clock;

    public RefundReconcileRunner(RefundItemRepository itemRepository, RefundRequestRepository requestRepository,
                                 RefundExecutionTx executionTx, RefundReconcileFacade facade,
                                 ObjectProvider<PaymentGateway> gatewayProvider, Clock clock) {
        this.itemRepository = itemRepository;
        this.requestRepository = requestRepository;
        this.executionTx = executionTx;
        this.facade = facade;
        this.gatewayProvider = gatewayProvider;
        this.clock = clock;
    }

    public void runOnce() {
        Instant staleBefore = clock.instant().minus(RefundReconcileFacade.STALE_PROCESSING);
        completeAwaitingRequests(staleBefore);
        if (gatewayProvider.getIfAvailable() == null) {
            return; // PG가 없는 환경: 항목 대조는 할 수 없음 (매번 오류 로그를 남기지 않음)
        }
        List<Long> itemIds = itemRepository.findReconcileTargetIds(RefundExecutionStatus.UNKNOWN,
            RefundExecutionStatus.PROCESSING, staleBefore, Limit.of(BATCH_SIZE));
        for (Long itemId : itemIds) {
            try {
                facade.reconcile(itemId);
            } catch (RuntimeException e) {
                log.error("환불 대조 중 오류: refund item {}", itemId, e);
            }
        }
    }

    // 결과 계산이 빠진 요청 정리 (#69 리뷰). PG를 부르지 않음
    private void completeAwaitingRequests(Instant staleBefore) {
        List<Long> refundIds = requestRepository.findAwaitingResultIds(
            List.of(RefundStatus.PROCESSING, RefundStatus.UNKNOWN),
            List.of(RefundExecutionStatus.SUCCEEDED, RefundExecutionStatus.FAILED),
            staleBefore, Limit.of(COMPLETION_BATCH_SIZE));
        for (Long refundId : refundIds) {
            try {
                executionTx.completeAwaiting(refundId, staleBefore);
            } catch (RuntimeException e) {
                log.error("환불 결과 계산 정리 중 오류: refund {}", refundId, e);
            }
        }
    }
}
