package com.ragdesk.platform.support.service;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WorkEventSignalService {

    private final ApplicationEventPublisher eventPublisher;

    /**
     * 업무 상태 변경과 이력 저장 직후 호출되는 변경 신호 등록
     * 호출한 업무 트랜잭션의 커밋 성공 후 STOMP 발행
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void appendWorkEventSignal(Long roomId, Long jobId) {
        eventPublisher.publishEvent(new WorkEventSignal(roomId, jobId));
    }

    public record WorkEventSignal(Long roomId, Long jobId) {}
}
