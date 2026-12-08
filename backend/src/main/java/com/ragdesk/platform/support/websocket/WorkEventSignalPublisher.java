package com.ragdesk.platform.support.websocket;

import com.ragdesk.platform.support.service.WorkEventSignalService.WorkEventSignal;
import com.ragdesk.platform.support.websocket.ChatMessageStompController.RoomEvent;
import java.time.Clock;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
@Profile("(local | test) & !prod")
public class WorkEventSignalPublisher {

    private final SimpMessagingTemplate messagingTemplate;
    private final Clock clock;

    /**
     * 업무 트랜잭션 커밋 성공 후 상담방 토픽으로 WORK_CHANGED 발행
     * payload의 jobId는 구독자의 업무 상세 REST 재조회에 사용
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void publishWorkChanged(WorkEventSignal signal) {
        String roomId = signal.roomId().toString();

        messagingTemplate.convertAndSend(
            "/topic/rooms/" + roomId,
            new RoomEvent<>(
                "WORK_CHANGED",
                UUID.randomUUID().toString(),
                roomId,
                clock.instant(),
                new WorkChanged(signal.jobId().toString())
            )
        );
    }

    public record WorkChanged(String jobId) {}
}
