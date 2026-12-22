package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.payment.refund.entity.RefundExecutionStatus;
import com.ragdesk.platform.payment.refund.repository.RefundItemRepository;
import java.time.Clock;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

// 자동 환불 대조 (#69): 불명·멈춘 항목을 찾아 하나씩 대조. 한 건이 실패해도 나머지는 계속
// 트랜잭션 없이 호출: 건마다 Facade가 자기 트랜잭션을 씀
@Component
public class RefundReconcileRunner {

    static final int BATCH_SIZE = 20;
    private static final Logger log = LoggerFactory.getLogger(RefundReconcileRunner.class);

    private final RefundItemRepository itemRepository;
    private final RefundReconcileFacade facade;
    private final ObjectProvider<PaymentGateway> gatewayProvider;
    private final Clock clock;

    public RefundReconcileRunner(RefundItemRepository itemRepository, RefundReconcileFacade facade,
                                 ObjectProvider<PaymentGateway> gatewayProvider, Clock clock) {
        this.itemRepository = itemRepository;
        this.facade = facade;
        this.gatewayProvider = gatewayProvider;
        this.clock = clock;
    }

    public void runOnce() {
        if (gatewayProvider.getIfAvailable() == null) {
            return; // PG가 없는 환경: 대조할 수 없음 (매번 오류 로그를 남기지 않음)
        }
        List<Long> itemIds = itemRepository.findReconcileTargetIds(RefundExecutionStatus.UNKNOWN,
            RefundExecutionStatus.PROCESSING, clock.instant().minus(RefundReconcileFacade.STALE_PROCESSING),
            Limit.of(BATCH_SIZE));
        for (Long itemId : itemIds) {
            try {
                facade.reconcile(itemId);
            } catch (RuntimeException e) {
                log.error("환불 대조 중 오류: refund item {}", itemId, e);
            }
        }
    }
}
