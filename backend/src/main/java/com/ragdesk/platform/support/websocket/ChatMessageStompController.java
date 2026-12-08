package com.ragdesk.platform.support.websocket;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.support.service.ChatMessageService;
import com.ragdesk.platform.support.service.ChatMessageService.AssignedAdmin;
import com.ragdesk.platform.support.service.ChatMessageService.SendResult;
import java.security.Principal;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;

@Controller
@RequiredArgsConstructor
@Profile("(local | test) & !prod")
public class ChatMessageStompController {

    private final ChatMessageService chatMessageService;
    private final SimpMessagingTemplate messagingTemplate;
    private final ChatSendRateLimiter chatSendRateLimiter;

    @MessageMapping("/rooms/{roomId}/messages")
    @SendToUser(destinations = "/queue/chat-acks", broadcast = false)
    public ChatAck send(
        @DestinationVariable("roomId") long roomId,
        @Payload ChatSendRequest request,
        Principal principal
    ) {
        LoginUser loginUser = requireLoginUser(principal);

        SendResult result;
        try {
            chatSendRateLimiter.check(loginUser.id());
            result = chatMessageService.send(
                roomId, loginUser, request.clientMessageId(), request.text()
            );
        } catch (BusinessException exception) {
            throw new ChatSendException(request.clientMessageId(), exception);
        }

        if (result.newlyCreated()) {
            String destination = "/topic/rooms/" + roomId;
            String roomIdValue = Long.toString(roomId);

            if (result.newAssignment() != null) {
                messagingTemplate.convertAndSend(destination, new RoomEvent<>(
                    "ASSIGNMENT_CHANGED",
                    UUID.randomUUID().toString(),
                    roomIdValue,
                    result.createdAt(),
                    new AssignmentChanged(result.newAssignment())
                ));
            }

            messagingTemplate.convertAndSend(destination, new RoomEvent<>(
                "MESSAGE_CREATED",
                UUID.randomUUID().toString(),
                roomIdValue,
                result.createdAt(),
                new MessageCreated(
                    Long.toString(result.messageId()),
                    Long.toString(result.seq()),
                    loginUser.id().toString(),
                    loginUser.role(),
                    request.text(),
                    result.createdAt(),
                    request.clientMessageId()
                )
            ));
        }

        return new ChatAck(
            request.clientMessageId(),
            Long.toString(result.messageId()),
            Long.toString(result.seq())
        );
    }

    @MessageExceptionHandler(ChatSendException.class)
    @SendToUser(destinations = "/queue/chat-errors", broadcast = false)
    public ChatError handleSendError(ChatSendException exception) {
        var errorCode = exception.businessException.errorCode();

        return new ChatError(
            exception.clientMessageId,
            errorCode.name(),
            errorCode.message(),
            UUID.randomUUID().toString()
        );
    }

    private LoginUser requireLoginUser(Principal principal) {
        if (principal instanceof Authentication authentication
            && authentication.isAuthenticated()
            && authentication.getPrincipal() instanceof LoginUser loginUser) {
            return loginUser;
        }

        throw new BadCredentialsException("STOMP 연결에 인증이 필요합니다.");
    }

    public record ChatSendRequest(String clientMessageId, String text) {}

    public record ChatAck(String clientMessageId, String messageId, String seq) {}

    public record ChatError(
        String clientMessageId,
        String code,
        String message,
        String requestId
    ) {}

    public record RoomEvent<T>(
        String type,
        String eventId,
        String roomId,
        Instant occurredAt,
        T payload
    ) {}

    public record MessageCreated(
        String id,
        String seq,
        String senderId,
        Role senderRole,
        String text,
        Instant createdAt,
        String clientMessageId
    ) {}

    public record AssignmentChanged(AssignedAdmin assignedAdmin) {}

    private static final class ChatSendException extends RuntimeException {

        private final String clientMessageId;
        private final BusinessException businessException;

        private ChatSendException(String clientMessageId, BusinessException exception) {
            super(exception);
            this.clientMessageId = clientMessageId;
            this.businessException = exception;
        }
    }
}
