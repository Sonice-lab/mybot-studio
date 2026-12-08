package com.ragdesk.platform.support.websocket;

import com.ragdesk.platform.support.websocket.ChatMessageStompController.RoomEvent;
import java.time.Clock;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class WorkEventSignalPublisher {

    private final SimpMessagingTemplate messagingTemplate;
    private final Clock clock;

    /**
     * 상담방 구독자에게 업무 상태 변경 알림 발행
     * 호출 시점은 업무 상태 변경 및 이력 저장 직후
     * jobId는 구독자의 업무 상세 재조회에 사용
     */
    public void publishWorkChanged(Long roomId, Long jobId) {
        String roomIdValue = roomId.toString();

        messagingTemplate.convertAndSend(
            "/topic/rooms/" + roomIdValue,
            new RoomEvent<>(
                "WORK_CHANGED",
                UUID.randomUUID().toString(),
                roomIdValue,
                clock.instant(),
                new WorkChanged(jobId.toString())
            )
        );
    }

    public record WorkChanged(String jobId) {}
}
