package com.ragdesk.platform.support.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.auth.AccessTokenIssuer;
import com.ragdesk.platform.account.auth.LoginSessionService;
import com.ragdesk.platform.account.repository.MemberAuthSessionRepository;
import com.ragdesk.platform.global.auth.DevLoginFilter;
import com.ragdesk.platform.global.auth.Role;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.ragdesk.platform.support.service.WorkEventSignalService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.converter.SimpleMessageConverter;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({
    TestcontainersConfiguration.class,
    WorkChangedBeforeCommitTest.TestJobStatusController.class
})
class WorkChangedBeforeCommitTest {

    private static final String UNDER_REVIEW = "UNDER_REVIEW";
    private static final String REVISION_REQUESTED = "REVISION_REQUESTED";
    private static final String SUBSCRIPTION_PROBE = "SUBSCRIPTION_PROBE";

    @LocalServerPort
    private int port;

    @Autowired
    private MockMvc mockMvc;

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

    @Autowired
    private SimpMessagingTemplate messagingTemplate;

    @Autowired
    private WorkEventSignalService workEventSignalService;

    private Fixture fixture;
    private WebSocketStompClient client;
    private StompSession session;

    @BeforeEach
    void setUp() {
        fixture = transactionTemplate.execute(transaction -> {
            String subject = UUID.randomUUID().toString();
            jdbc.update("""
                INSERT INTO members (issuer, subject, email, name, phone, role, status)
                VALUES (?, ?, ?, ?, ?, 'CLIENT', 'ACTIVE')
                """, "work-changed-test", subject, subject + "@example.com",
                "테스트 고객", "010-0000-0001");
            long customerId = lastInsertedId();

            jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", customerId);
            long workspaceId = lastInsertedId();

            jdbc.update("""
                INSERT INTO bots (workspace_id, public_id, lifecycle)
                VALUES (?, ?, 'DRAFT')
                """, workspaceId, UUID.randomUUID().toString());
            long botId = lastInsertedId();

            jdbc.update("""
                INSERT INTO support_rooms
                    (workspace_id, bot_id, type, status, last_activity_at)
                VALUES (?, ?, 'PRODUCTION', 'OPEN', UTC_TIMESTAMP(6))
                """, workspaceId, botId);
            long roomId = lastInsertedId();

            jdbc.update("""
                INSERT INTO production_jobs (room_id, bot_id, kind, status)
                VALUES (?, ?, 'NEW', ?)
                """, roomId, botId, UNDER_REVIEW);
            long jobId = lastInsertedId();

            return new Fixture(customerId, workspaceId, botId, roomId, jobId);
        });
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
                transactionTemplate.executeWithoutResult(transaction -> {
                    jdbc.update("DELETE FROM production_jobs WHERE id = ?", fixture.jobId());
                    jdbc.update("DELETE FROM support_rooms WHERE id = ?", fixture.roomId());
                    jdbc.update("DELETE FROM bots WHERE id = ?", fixture.botId());
                    jdbc.update("DELETE FROM workspaces WHERE id = ?", fixture.workspaceId());
                    jdbc.update("DELETE FROM member_auth_sessions WHERE member_id = ?", fixture.customerId());
                    jdbc.update("DELETE FROM members WHERE id = ?", fixture.customerId());
                });
            }
        }
    }

    @Test
    void receivesWorkChangedOnlyAfterCommitAndReadsNewStatus() throws Exception {
        var workChanged = subscribeToRoom();
        var readyToCommit = new CountDownLatch(1);
        var allowCommit = new CountDownLatch(1);

        try (var executor = Executors.newSingleThreadExecutor()) {
            var update = executor.submit(() ->
                transactionTemplate.executeWithoutResult(transaction -> {
                    int updated = jdbc.update(
                        "UPDATE production_jobs SET status = ? WHERE id = ?",
                        REVISION_REQUESTED, fixture.jobId()
                    );
                    assertThat(updated).isEqualTo(1);

                    workEventSignalService.appendWorkEventSignal(fixture.roomId(), fixture.jobId());

                    // 상태 변경과 발행 호출을 마친 뒤 커밋 직전에서 대기
                    readyToCommit.countDown();
                    awaitCommitPermission(allowCommit);
                })
            );

            try {
                assertThat(readyToCommit.await(10, TimeUnit.SECONDS))
                    .as("업무 트랜잭션의 커밋 직전 도달")
                    .isTrue();

                assertJobStatus(UNDER_REVIEW);

                assertThatThrownBy(() -> workChanged.get(2, TimeUnit.SECONDS))
                    .as("업무 커밋 전 WORK_CHANGED 미수신")
                    .isInstanceOf(TimeoutException.class);
            } finally {
                allowCommit.countDown();
            }

            update.get(10, TimeUnit.SECONDS);

            String event = workChanged.get(10, TimeUnit.SECONDS);
            assertThat(JsonPath.<String>read(event, "$.type"))
                .isEqualTo("WORK_CHANGED");
            assertThat(JsonPath.<String>read(event, "$.roomId"))
                .isEqualTo(Long.toString(fixture.roomId()));
            assertThat(JsonPath.<String>read(event, "$.payload.jobId"))
                .isEqualTo(Long.toString(fixture.jobId()));

            assertJobStatus(REVISION_REQUESTED);
        }
    }

    /**
     * 상담방 토픽 연결 및 WORK_CHANGED 수신 대기 등록
     */
    private CompletableFuture<String> subscribeToRoom() throws Exception {
        long memberId = fixture.customerId();
        loginSessionService.start(memberId);
        var loginSession = sessionRepository.findById(memberId).orElseThrow();
        String token = accessTokenIssuer.issue(
            memberId, Role.CLIENT, loginSession.getSessionId(), loginSession.getExpiresAt()
        ).accessToken();

        var connectHeaders = new StompHeaders();
        connectHeaders.set("Authorization", "Bearer " + token);

        client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new SimpleMessageConverter());

        session = client.connectAsync(
            "ws://localhost:" + port + "/ws",
            new WebSocketHttpHeaders(),
            connectHeaders,
            new StompSessionHandlerAdapter() {}
        ).get(10, TimeUnit.SECONDS);

        var subscriptionReady = new CountDownLatch(1);
        var workChanged = new CompletableFuture<String>();
        String topic = "/topic/rooms/" + fixture.roomId();

        session.subscribe(topic, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return byte[].class;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                String body = new String((byte[]) payload, StandardCharsets.UTF_8);
                String type = JsonPath.read(body, "$.type");

                if (SUBSCRIPTION_PROBE.equals(type)) {
                    subscriptionReady.countDown();
                } else if ("WORK_CHANGED".equals(type)) {
                    workChanged.complete(body);
                }
            }
        });

        // 동일 토픽의 확인 메시지 수신으로 실제 구독 완료 확인
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (subscriptionReady.getCount() > 0 && System.nanoTime() < deadline) {
            messagingTemplate.convertAndSend(
                topic,
                Map.of("type", SUBSCRIPTION_PROBE),
                Map.of()
            );
            subscriptionReady.await(100, TimeUnit.MILLISECONDS);
        }

        assertThat(subscriptionReady.getCount()).as("상담방 토픽 구독 확인").isZero();
        return workChanged;
    }

    private void awaitCommitPermission(CountDownLatch allowCommit) {
        try {
            if (!allowCommit.await(20, TimeUnit.SECONDS)) {
                throw new IllegalStateException("업무 커밋 대기 시간 초과");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("업무 커밋 대기 중 인터럽트 발생", exception);
        }
    }

    private void assertJobStatus(String expectedStatus) throws Exception {
        mockMvc.perform(get("/__test/work-jobs/{jobId}", fixture.jobId())
                .header(DevLoginFilter.USER_ID_HEADER, Long.toString(fixture.customerId()))
                .header(DevLoginFilter.ROLE_HEADER, "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value(expectedStatus));
    }

    private long lastInsertedId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private record Fixture(long customerId, long workspaceId, long botId, long roomId, long jobId) {}

    @RestController
    static class TestJobStatusController {

        private final JdbcTemplate jdbc;

        TestJobStatusController(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        // 변경 트랜잭션과 분리된 요청에서 커밋된 업무 상태 조회
        @GetMapping("/__test/work-jobs/{jobId}")
        Map<String, String> getJobStatus(@PathVariable("jobId") long jobId) {
            String jobStatus = jdbc.queryForObject(
                "SELECT status FROM production_jobs WHERE id = ?", String.class, jobId
            );
            return Map.of("status", jobStatus);
        }
    }
}
