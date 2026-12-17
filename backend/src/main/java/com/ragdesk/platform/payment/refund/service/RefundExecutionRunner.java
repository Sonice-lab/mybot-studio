package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;

// 승인된 환불을 찾아 하나씩 실행 (#31 4차, API-07-05 "실행은 별도 내부 선점")
// 트랜잭션 없이 호출: 건마다 Facade가 자기 트랜잭션(TX A·B)을 씀. 한 건이 실패해도 나머지는 계속
// 두 실행이 같은 건을 집어도 TX A의 요청 행 잠금·재확인으로 한쪽만 실행됨
@Component
public class RefundExecutionRunner {

    static final int BATCH_SIZE = 10;

    private static final Logger log = LoggerFactory.getLogger(RefundExecutionRunner.class);

    private final RefundRequestRepository requestRepository;
    private final RefundExecutionFacade facade;

    public RefundExecutionRunner(RefundRequestRepository requestRepository, RefundExecutionFacade facade) {
        this.requestRepository = requestRepository;
        this.facade = facade;
    }

    // 한 번에 최대 10건. 남은 건은 다음 차례에 (오래된 순)
    public void runOnce() {
        List<Long> refundIds = requestRepository.findExecutableIds(RefundStatus.APPROVED, Limit.of(BATCH_SIZE));
        for (Long refundId : refundIds) {
            try {
                facade.execute(refundId);
            } catch (RuntimeException e) {
                // 시작 전 오류(조건 불일치 등)는 승인 상태로 남아 다음 차례에 다시 시도됨 → 로그로 운영자가 확인
                log.error("환불 실행 중 오류: refund {}", refundId, e);
            }
        }
    }
}
