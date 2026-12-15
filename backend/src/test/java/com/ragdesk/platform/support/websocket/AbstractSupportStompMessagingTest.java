package com.ragdesk.platform.support.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

import com.jayway.jsonpath.JsonPath;
import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.auth.AccessTokenIssuer;
import com.ragdesk.platform.account.auth.LoginSessionService;
import com.ragdesk.platform.account.repository.MemberAuthSessionRepository;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.support.service.ChatMessageService;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.converter.SimpleMessageConverter;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.messaging.WebSocketStompClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({
    TestcontainersConfiguration.class,
    AbstractSupportStompMessagingTest.OrderedReceiveConfiguration.class
})
abstract class AbstractSupportStompMessagingTest {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private LoginSessionService loginSessionService;

    @Autowired
    private MemberAuthSessionRepository sessionRepository;

    @Autowired
    private AccessTokenIssuer accessTokenIssuer;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoSpyBean
    private StompAccessInterceptor stompAccessInterceptor;

    @MockitoSpyBean
    private ChatMessageService chatMessageService;

    private Fixture fixture;
    private WebSocketStompClient client;
    private StompSession session;

    @BeforeEach
    void setUp() {
        fixture = transactionTemplate.execute(status -> {
            long ownerId = insertCustomer();
            long otherCustomerId = insertCustomer();
            long adminId = insertAdmin();
            long ownerWorkspaceId = insertWorkspace(ownerId);
            long otherWorkspaceId = insertWorkspace(otherCustomerId);

            jdbc.update("""
                INSERT INTO bots (workspace_id, public_id, lifecycle)
                VALUES (?, ?, 'DRAFT')
                """, ownerWorkspaceId, UUID.randomUUID().toString());
            long botId = lastInsertedId();

            jdbc.update("""
                INSERT INTO support_rooms
                    (workspace_id, bot_id, type, status, last_activity_at)
                VALUES (?, ?, 'PRODUCTION', 'OPEN', UTC_TIMESTAMP(6))
                """, ownerWorkspaceId, botId);
            long roomId = lastInsertedId();

            return new Fixture(
                ownerId, otherCustomerId, adminId,
                ownerWorkspaceId, otherWorkspaceId, botId, roomId
            );
        });

        client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new SimpleMessageConverter());
    }

    @AfterEach
    void cleanUp() {
        try {
            if (session != null && session.isConnected()) {
                session.disconnect();
            }
        } finally {
            if (client != null) {
                client.stop();
            }

            if (fixture != null) {
                transactionTemplate.executeWithoutResult(status -> {
                    jdbc.update(
                        "DELETE FROM support_messages WHERE room_id = ?", fixture.roomId()
                    );
                    jdbc.update(
                        "DELETE FROM support_assignments WHERE room_id = ?", fixture.roomId()
                    );
                    jdbc.update(
                        "DELETE FROM support_rooms WHERE id = ?", fixture.roomId()
                    );
                    jdbc.update("DELETE FROM bots WHERE id = ?", fixture.botId());
                    jdbc.update(
                        "DELETE FROM workspaces WHERE id IN (?, ?)",
                        fixture.ownerWorkspaceId(), fixture.otherWorkspaceId()
                    );
                    jdbc.update(
                        "DELETE FROM member_auth_sessions WHERE member_id IN (?, ?, ?)",
                        fixture.ownerId(), fixture.otherCustomerId(), fixture.adminId()
                    );
                    jdbc.update(
                        "DELETE FROM members WHERE id IN (?, ?, ?)",
                        fixture.ownerId(), fixture.otherCustomerId(), fixture.adminId()
                    );
                });
            }
        }
    }

    @Test
    void publishesRoomEventOnceAndReturnsTheSameAckOnRetry() throws Exception {
        connectAs(fixture.ownerId());

        BlockingQueue<String> roomEvents = subscribe("/topic/rooms/" + fixture.roomId());
        BlockingQueue<String> acks = subscribe("/user/queue/chat-acks");
        String clientMessageId = UUID.randomUUID().toString();

        sendMessage(clientMessageId, "첫 상담 메시지");

        String firstAck = receive(acks, "첫 전송 ACK");
        String event = receive(roomEvents, "방 메시지 이벤트");
        String messageId = readString(firstAck, "$.messageId");

        assertThat(readString(firstAck, "$.clientMessageId")).isEqualTo(clientMessageId);
        assertThat(readString(firstAck, "$.seq")).isEqualTo("1");
        assertThat(readString(event, "$.type")).isEqualTo("MESSAGE_CREATED");
        assertThat(readString(event, "$.roomId")).isEqualTo(Long.toString(fixture.roomId()));
        assertThat(readString(event, "$.payload.id")).isEqualTo(messageId);
        assertThat(readString(event, "$.payload.seq")).isEqualTo("1");
        assertThat(readString(event, "$.payload.senderId"))
            .isEqualTo(Long.toString(fixture.ownerId()));
        assertThat(readString(event, "$.payload.senderRole")).isEqualTo("CLIENT");
        assertThat(readString(event, "$.payload.clientMessageId")).isEqualTo(clientMessageId);
        assertThat(readString(event, "$.payload.text")).isEqualTo("첫 상담 메시지");
        assertThat(messageCount()).isEqualTo(1L);

        sendMessage(clientMessageId, "첫 상담 메시지");

        String retryAck = receive(acks, "재전송 ACK");

        assertThat(readString(retryAck, "$.clientMessageId")).isEqualTo(clientMessageId);
        assertThat(readString(retryAck, "$.messageId")).isEqualTo(messageId);
        assertThat(readString(retryAck, "$.seq")).isEqualTo("1");
        assertThat(roomEvents.poll(1, TimeUnit.SECONDS))
            .as("재전송으로 추가 방 이벤트가 오지 않아야 함")
            .isNull();
        assertThat(messageCount()).isEqualTo(1L);
    }

    @Test
    void returnsPrivateErrorWhenAnotherCustomerSendsToTheRoom() throws Exception {
        connectAs(fixture.otherCustomerId());

        BlockingQueue<String> errors = subscribe("/user/queue/chat-errors");
        String clientMessageId = UUID.randomUUID().toString();

        sendMessage(clientMessageId, "다른 고객의 전송");

        String error = receive(errors, "개인 오류 응답");

        assertThat(readString(error, "$.clientMessageId")).isEqualTo(clientMessageId);
        assertThat(readString(error, "$.code")).isEqualTo("RESOURCE_NOT_FOUND");
        assertThat(readString(error, "$.requestId")).isNotBlank();
        assertThat(messageCount()).isZero();
        assertThat(session.isConnected()).isTrue();
    }

    @Test
    void returnsValidationFailedWhenMessageJsonIsMalformed() throws Exception {
        connectAs(fixture.ownerId());

        BlockingQueue<String> errors = subscribe("/user/queue/chat-errors");

        var headers = new StompHeaders();
        headers.setDestination("/app/rooms/" + fixture.roomId() + "/messages");
        headers.setContentType(MediaType.APPLICATION_JSON);

        String malformedJson = "{\"clientMessageId\":";
        session.send(headers, malformedJson.getBytes(StandardCharsets.UTF_8));

        String error = receive(errors, "잘못된 JSON의 검증 오류 응답");
        assertThat(readString(error, "$.code")).isEqualTo("VALIDATION_FAILED");
        assertThat(readString(error, "$.message"))
            .isEqualTo(CommonErrorCode.VALIDATION_FAILED.message());
        assertThat(readString(error, "$.requestId")).isNotBlank();
        assertThat(messageCount()).isZero();
        assertThat(session.isConnected()).isTrue();
    }

    @Test
    void returnsCorrelatedValidationFailedWhenMessageTextIsBlank() throws Exception {
        connectAs(fixture.ownerId());

        BlockingQueue<String> errors = subscribe("/user/queue/chat-errors");
        String clientMessageId = UUID.randomUUID().toString();

        sendMessage(clientMessageId, " ");

        String error = receive(errors, "빈 메시지의 검증 오류 응답");
        assertThat(readString(error, "$.clientMessageId")).isEqualTo(clientMessageId);
        assertThat(readString(error, "$.code")).isEqualTo("VALIDATION_FAILED");
        assertThat(readString(error, "$.message"))
            .isEqualTo(CommonErrorCode.VALIDATION_FAILED.message());
        assertThat(readString(error, "$.requestId")).isNotBlank();
        assertThat(messageCount()).isZero();
        assertThat(session.isConnected()).isTrue();
    }

    @Test
    void returnsCorrelatedErrorWhenMessagePersistenceFails() throws Exception {
        connectAs(fixture.ownerId());

        BlockingQueue<String> errors = subscribe("/user/queue/chat-errors");
        BlockingQueue<String> acks = subscribe("/user/queue/chat-acks");
        String clientMessageId = UUID.randomUUID().toString();

        doThrow(new DataAccessResourceFailureException("test database failure"))
            .when(chatMessageService).send(anyLong(), any(), anyString(), anyString());

        sendMessage(clientMessageId, "저장에 실패하는 메시지");

        String error = receive(errors, "저장 실패 응답");
        assertThat(readString(error, "$.clientMessageId")).isEqualTo(clientMessageId);
        assertThat(readString(error, "$.code")).isEqualTo("INTERNAL_ERROR");
        assertThat(readString(error, "$.message"))
            .isEqualTo(CommonErrorCode.INTERNAL_ERROR.message());
        assertThat(readString(error, "$.requestId")).isNotBlank();
        assertThat(acks.poll(1, TimeUnit.SECONDS)).isNull();
        assertThat(session.isConnected()).isTrue();
    }

    @Test
    void assignsFirstAdminAndPublishesAssignmentAndMessageEvents() throws Exception {
        connectAs(fixture.adminId(), Role.ADMIN);

        BlockingQueue<String> roomEvents = subscribe("/topic/rooms/" + fixture.roomId());
        BlockingQueue<String> acks = subscribe("/user/queue/chat-acks");
        String clientMessageId = UUID.randomUUID().toString();

        sendMessage(clientMessageId, "운영자 첫 응답");

        String ack = receive(acks, "운영자 첫 전송 ACK");
        String firstEvent = receive(roomEvents, "첫 번째 방 이벤트");
        String secondEvent = receive(roomEvents, "두 번째 방 이벤트");

        String firstType = readString(firstEvent, "$.type");
        String secondType = readString(secondEvent, "$.type");

        assertThat(firstType).isIn("ASSIGNMENT_CHANGED", "MESSAGE_CREATED");
        assertThat(secondType).isIn("ASSIGNMENT_CHANGED", "MESSAGE_CREATED");
        assertThat(firstType).isNotEqualTo(secondType);

        boolean assignmentArrivedFirst = "ASSIGNMENT_CHANGED".equals(firstType);
        String assignmentEvent = assignmentArrivedFirst ? firstEvent : secondEvent;
        String messageEvent = assignmentArrivedFirst ? secondEvent : firstEvent;

        assertThat(readString(assignmentEvent, "$.roomId"))
            .isEqualTo(Long.toString(fixture.roomId()));
        assertThat(readString(assignmentEvent, "$.payload.assignedAdmin.id"))
            .isEqualTo(Long.toString(fixture.adminId()));
        assertThat(readString(assignmentEvent, "$.payload.assignedAdmin.name"))
            .isEqualTo("테스트 운영자");

        assertThat(readString(ack, "$.clientMessageId")).isEqualTo(clientMessageId);
        assertThat(readString(ack, "$.seq")).isEqualTo("1");
        assertThat(readString(messageEvent, "$.payload.id"))
            .isEqualTo(readString(ack, "$.messageId"));
        assertThat(readString(messageEvent, "$.payload.senderRole")).isEqualTo("ADMIN");

        Long assignedAdminId = jdbc.queryForObject(
            "SELECT assigned_admin_id FROM support_rooms WHERE id = ?",
            Long.class,
            fixture.roomId()
        );
        Long assignmentCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM support_assignments WHERE room_id = ?",
            Long.class,
            fixture.roomId()
        );

        assertThat(assignedAdminId).isEqualTo(fixture.adminId());
        assertThat(assignmentCount).isEqualTo(1L);
        assertThat(messageCount()).isEqualTo(1L);
    }

    @Test
    void rejectsTwentyFirstSendFromTheSameMember() throws Exception {
        connectAs(fixture.ownerId());

        BlockingQueue<String> acks = subscribe("/user/queue/chat-acks");
        BlockingQueue<String> errors = subscribe("/user/queue/chat-errors");

        for (int seq = 1; seq <= 20; seq++) {
            String clientMessageId = UUID.randomUUID().toString();
            sendMessage(clientMessageId, "전송 제한 검증 " + seq);

            String ack = receive(acks, seq + "번째 전송 ACK");
            assertThat(readString(ack, "$.clientMessageId")).isEqualTo(clientMessageId);
            assertThat(readString(ack, "$.seq")).isEqualTo(Integer.toString(seq));
        }

        String rejectedMessageId = UUID.randomUUID().toString();
        sendMessage(rejectedMessageId, "21번째 전송");

        String error = receive(errors, "21번째 전송의 개인 오류 응답");
        assertThat(readString(error, "$.clientMessageId")).isEqualTo(rejectedMessageId);
        assertThat(readString(error, "$.code")).isEqualTo("RATE_LIMITED");
        assertThat(messageCount()).isEqualTo(20L);

        Long nextSeq = jdbc.queryForObject(
            "SELECT next_seq FROM support_rooms WHERE id = ?",
            Long.class,
            fixture.roomId()
        );
        assertThat(nextSeq).isEqualTo(21L);
        assertThat(session.isConnected()).isTrue();
    }

    @Test
    void rejectsSubscriptionToAnotherCustomersRoom() throws Exception {
        var rejection = observeInboundRejection(StompCommand.SUBSCRIBE);
        connectAs(fixture.otherCustomerId());

        subscribe("/topic/rooms/" + fixture.roomId());

        assertThat(rejection.get(5, TimeUnit.SECONDS))
            .isInstanceOfSatisfying(BusinessException.class, exception ->
                assertThat(exception.errorCode())
                    .isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND)
            );
        assertThat(messageCount()).isZero();
    }

    @Test
    void rejectsDirectSendToTheRoomBrokerTopic() throws Exception {
        var rejection = observeInboundRejection(StompCommand.SEND);
        connectAs(fixture.ownerId());

        var headers = new StompHeaders();
        headers.setDestination("/topic/rooms/" + fixture.roomId());
        headers.setContentType(MediaType.APPLICATION_JSON);

        String payload = """
            {"clientMessageId":"%s","text":"브로커 직접 전송 검증"}
            """.formatted(UUID.randomUUID());

        session.send(headers, payload.getBytes(StandardCharsets.UTF_8));

        assertThat(rejection.get(5, TimeUnit.SECONDS))
            .isInstanceOf(AccessDeniedException.class);
        assertThat(messageCount()).isZero();
    }

    private void connectAs(long memberId) throws Exception {
        connectAs(memberId, Role.CLIENT);
    }

    private void connectAs(long memberId, Role role) throws Exception {
        loginSessionService.start(memberId);
        var loginSession = sessionRepository.findById(memberId).orElseThrow();
        String token = accessTokenIssuer.issue(
            memberId, role, loginSession.getSessionId(), loginSession.getExpiresAt()
        ).accessToken();

        var connectHeaders = new StompHeaders();
        connectHeaders.set("Authorization", "Bearer " + token);

        session = client.connectAsync(
            "ws://localhost:" + port + "/ws",
            new WebSocketHttpHeaders(),
            connectHeaders,
            new StompSessionHandlerAdapter() {}
        ).get(10, TimeUnit.SECONDS);
    }

    private CompletableFuture<RuntimeException> observeInboundRejection(
        StompCommand expectedCommand
    ) {
        var rejection = new CompletableFuture<RuntimeException>();

        doAnswer(invocation -> {
            Message<?> message = invocation.getArgument(0);
            StompHeaderAccessor headers =
                MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);

            boolean targetCommand = headers != null
                && expectedCommand.equals(headers.getCommand());

            try {
                Object result = invocation.callRealMethod();

                if (targetCommand) {
                    rejection.completeExceptionally(
                        new AssertionError(expectedCommand + " 요청이 거절되어야 합니다.")
                    );
                }

                return result;
            } catch (RuntimeException exception) {
                if (targetCommand) {
                    rejection.complete(exception);
                }
                throw exception;
            }
        }).when(stompAccessInterceptor).preSend(any(), any(MessageChannel.class));

        return rejection;
    }

    private BlockingQueue<String> subscribe(String destination) {
        BlockingQueue<String> messages = new LinkedBlockingQueue<>();

        session.subscribe(destination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return byte[].class;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                messages.add(new String((byte[]) payload, StandardCharsets.UTF_8));
            }
        });

        return messages;
    }

    private void sendMessage(String clientMessageId, String text) {
        var headers = new StompHeaders();
        headers.setDestination("/app/rooms/" + fixture.roomId() + "/messages");
        headers.setContentType(MediaType.APPLICATION_JSON);

        String payload = """
            {"clientMessageId":"%s","text":"%s"}
            """.formatted(clientMessageId, text);

        session.send(headers, payload.getBytes(StandardCharsets.UTF_8));
    }

    private String receive(BlockingQueue<String> queue, String description)
        throws InterruptedException {
        String message = queue.poll(5, TimeUnit.SECONDS);
        assertThat(message).as(description).isNotNull();
        return message;
    }

    private String readString(String json, String path) {
        return JsonPath.read(json, path);
    }

    private long messageCount() {
        return jdbc.queryForObject(
            "SELECT COUNT(*) FROM support_messages WHERE room_id = ?",
            Long.class,
            fixture.roomId()
        );
    }

    private long insertCustomer() {
        String subject = UUID.randomUUID().toString();

        jdbc.update("""
            INSERT INTO members (issuer, subject, email, name, phone, role, status)
            VALUES (?, ?, ?, '테스트 고객', '010-0000-0001', 'CLIENT', 'ACTIVE')
            """, "support-stomp-test", subject, subject + "@example.com");

        return lastInsertedId();
    }

    private long insertAdmin() {
        String subject = UUID.randomUUID().toString();

        jdbc.update("""
            INSERT INTO members (issuer, subject, email, name, role, status)
            VALUES (?, ?, ?, '테스트 운영자', 'ADMIN', 'ACTIVE')
            """, "support-stomp-test", subject, subject + "@example.com");

        return lastInsertedId();
    }

    private long insertWorkspace(long memberId) {
        jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        return lastInsertedId();
    }

    private long lastInsertedId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private record Fixture(
        long ownerId,
        long otherCustomerId,
        long adminId,
        long ownerWorkspaceId,
        long otherWorkspaceId,
        long botId,
        long roomId
    ) {}

    @TestConfiguration(proxyBeanMethods = false)
    static class OrderedReceiveConfiguration implements WebSocketMessageBrokerConfigurer {

        @Bean
        @Primary
        Clock stompTestClock() {
            return Clock.fixed(
                Instant.parse("2026-12-07T06:00:00Z"),
                ZoneOffset.UTC
            );
        }

        @Override
        public void registerStompEndpoints(StompEndpointRegistry registry) {
            registry.setPreserveReceiveOrder(true);
        }
    }
}
