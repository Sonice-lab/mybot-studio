package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.application.repository.QuoteRepository;
import com.ragdesk.platform.support.service.WorkEventSignalService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ProductionPaymentWorkSignalService {

    private final QuoteRepository quoteRepository;
    private final ProductionJobRepository productionJobRepository;
    private final WorkEventSignalService workEventSignalService;

    /**
     * 제작 결제 상태 변경에 연결된 업무 변경 신호를 등록한다.
     * 실제 STOMP 발행은 결제 변경 트랜잭션의 커밋 성공 후 이루어진다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void appendPaymentChangedSignal(Long quoteId, Long botId) {
        if (quoteId == null || botId == null) {
            return;
        }

        quoteRepository.findJobIdByQuoteId(quoteId)
            .flatMap(productionJobRepository::findById)
            .filter(job -> botId.equals(job.getBotId()))
            .ifPresent(job -> workEventSignalService.appendWorkEventSignal(
                job.getRoomId(),
                job.getId()
            ));
    }
}
