package com.ragdesk.platform.support.websocket;

import com.ragdesk.platform.account.auth.AccessTokenAuthenticator;
import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.support.service.SupportRoomService;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Profile("(local | test) & !prod")
public class StompAccessInterceptor implements ChannelInterceptor {

    private static final Pattern ROOM_SUBSCRIPTION =
        Pattern.compile("/topic/rooms/([1-9][0-9]*)");

    private static final Pattern ROOM_MESSAGE_SEND =
        Pattern.compile("/app/rooms/([1-9][0-9]*)/messages");

    private static final String CHAT_ACKS = "/user/queue/chat-acks";
    private static final String CHAT_ERRORS = "/user/queue/chat-errors";

    private final AccountService accountService;
    private final SupportRoomService supportRoomService;
    private final JwtDecoder jwtDecoder;
    private final AccessTokenAuthenticator accessTokenAuthenticator;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor headers =
            MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);

        if (headers == null || headers.getCommand() == null) {
            return message;
        }

        switch (headers.getCommand()) {
            case CONNECT, STOMP -> authenticateConnect(headers);
            case SUBSCRIBE -> authorizeSubscription(headers);
            case SEND -> authorizeSend(headers);
            case UNSUBSCRIBE -> requireLoginUser(headers);
            case DISCONNECT -> {
                return message;
            }
            default -> throw new AccessDeniedException("허용되지 않은 STOMP 명령입니다.");
        }

        return message;
    }

    private void authenticateConnect(StompHeaderAccessor headers) {
        String authorization = headers.getFirstNativeHeader("Authorization");
        String bearerPrefix = "Bearer ";

        if (authorization == null
            || !authorization.regionMatches(true, 0, bearerPrefix, 0, bearerPrefix.length())) {
            throw new BadCredentialsException("STOMP 연결에 Bearer 토큰이 필요합니다.");
        }

        String accessToken = authorization.substring(bearerPrefix.length()).trim();
        if (accessToken.isEmpty()) {
            throw new BadCredentialsException("STOMP 연결에 Bearer 토큰이 필요합니다.");
        }

        Authentication authentication;
        try {
            authentication = accessTokenAuthenticator.authenticate(jwtDecoder.decode(accessToken));
        } catch (JwtException exception) {
            throw new BadCredentialsException("유효하지 않은 STOMP 액세스 토큰입니다.", exception);
        }

        LoginUser loginUser = (LoginUser) authentication.getPrincipal();
        accountService.requireActiveMember(loginUser);
        headers.setUser(authentication);
    }

    private void authorizeSubscription(StompHeaderAccessor headers) {
        LoginUser loginUser = requireLoginUser(headers);
        String destination = headers.getDestination();

        if (CHAT_ACKS.equals(destination) || CHAT_ERRORS.equals(destination)) {
            accountService.requireActiveMember(loginUser);
            return;
        }

        long roomId = requireRoomId(destination, ROOM_SUBSCRIPTION);
        supportRoomService.requireRoomAccess(roomId, loginUser);
    }

    private void authorizeSend(StompHeaderAccessor headers) {
        requireLoginUser(headers);
        requireRoomId(headers.getDestination(), ROOM_MESSAGE_SEND);
    }

    private long requireRoomId(String destination, Pattern allowedDestination) {
        if (destination == null) {
            throw new AccessDeniedException("STOMP 목적지가 필요합니다.");
        }

        var match = allowedDestination.matcher(destination);
        if (!match.matches()) {
            throw new AccessDeniedException("허용되지 않은 STOMP 목적지입니다.");
        }

        try {
            return Long.parseLong(match.group(1));
        } catch (NumberFormatException exception) {
            throw new AccessDeniedException("상담방 ID가 올바르지 않습니다.", exception);
        }
    }

    private LoginUser requireLoginUser(StompHeaderAccessor headers) {
        if (!(headers.getUser() instanceof Authentication authentication)
            || !authentication.isAuthenticated()
            || !(authentication.getPrincipal() instanceof LoginUser loginUser)) {
            throw new BadCredentialsException("STOMP 연결에 인증이 필요합니다.");
        }

        return loginUser;
    }
}
