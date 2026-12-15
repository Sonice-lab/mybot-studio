package com.ragdesk.platform.support.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.auth.AccessTokenIssuer;
import com.ragdesk.platform.account.auth.LoginSessionService;
import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.repository.MemberAuthSessionRepository;
import com.ragdesk.platform.account.repository.MemberRepository;
import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
abstract class AbstractSupportStompConnectionTest {

    @LocalServerPort
    private int port;

    @MockitoBean
    private AccountService accountService;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private MemberAuthSessionRepository sessionRepository;

    @Autowired
    private LoginSessionService loginSessionService;

    @Autowired
    private AccessTokenIssuer accessTokenIssuer;

    @Test
    void connectsWithValidAccessTokenInStompHeaders() throws Exception {
        long memberId = createMember();

        try {
            assertConnectAccepted(loginAndIssueToken(memberId));
            verify(accountService).requireActiveMember(new LoginUser(memberId, Role.CLIENT));
        } finally {
            deleteMember(memberId);
        }
    }

    @Test
    void rejectsPreviousAccessTokenAfterRelogin() throws Exception {
        long memberId = createMember();

        try {
            String previousToken = loginAndIssueToken(memberId);
            assertConnectAccepted(previousToken);

            String currentToken = loginAndIssueToken(memberId);
            assertThat(currentToken).isNotEqualTo(previousToken);

            assertConnectRejected("Authorization:Bearer " + previousToken + "\n");
            assertConnectAccepted(currentToken);
        } finally {
            deleteMember(memberId);
        }
    }

    @Test
    void rejectsConnectWithoutAuthenticationAfterSuccessfulHandshake() throws Exception {
        assertConnectRejected("");
    }

    @Test
    void rejectsConnectWithInvalidTokenAfterSuccessfulHandshake() throws Exception {
        assertConnectRejected("Authorization:Bearer invalid-token\n");
    }

    private long createMember() {
        String subject = "stomp-" + UUID.randomUUID();

        return memberRepository.save(Member.newClient(
            "https://accounts.google.com",
            subject,
            subject + "@example.com",
            Instant.now()
        )).getId();
    }

    private String loginAndIssueToken(long memberId) {
        loginSessionService.start(memberId);
        var loginSession = sessionRepository.findById(memberId).orElseThrow();

        return accessTokenIssuer.issue(
            memberId,
            Role.CLIENT,
            loginSession.getSessionId(),
            loginSession.getExpiresAt()
        ).accessToken();
    }

    private void assertConnectAccepted(String token) throws Exception {
        var client = new WebSocketStompClient(new StandardWebSocketClient());
        StompSession session = null;

        try {
            var connectHeaders = new StompHeaders();
            connectHeaders.set("Authorization", "Bearer " + token);

            session = client.connectAsync(
                websocketUrl(),
                new WebSocketHttpHeaders(),
                connectHeaders,
                new StompSessionHandlerAdapter() {}
            ).get(10, TimeUnit.SECONDS);

            assertThat(session.isConnected()).isTrue();
        } finally {
            try {
                if (session != null && session.isConnected()) {
                    session.disconnect();
                }
            } finally {
                client.stop();
            }
        }
    }

    private void assertConnectRejected(String authorizationHeader) throws Exception {
        var firstFrame = new CompletableFuture<String>();

        try (var client = HttpClient.newHttpClient()) {
            WebSocket socket = client.newWebSocketBuilder()
                .subprotocols("v12.stomp")
                .buildAsync(URI.create(websocketUrl()), new WebSocket.Listener() {

                    private final StringBuilder payload = new StringBuilder();

                    @Override
                    public CompletionStage<?> onText(
                        WebSocket webSocket, CharSequence data, boolean last
                    ) {
                        payload.append(data);
                        int frameEnd = payload.indexOf("\0");

                        if (frameEnd >= 0) {
                            firstFrame.complete(payload.substring(0, frameEnd));
                        }

                        webSocket.request(1);
                        return CompletableFuture.completedFuture(null);
                    }

                    @Override
                    public void onError(WebSocket webSocket, Throwable error) {
                        firstFrame.completeExceptionally(error);
                    }
                })
                .get(10, TimeUnit.SECONDS);

            try {
                socket.sendText(
                    "CONNECT\naccept-version:1.2\nhost:localhost\n"
                        + authorizationHeader + "\n\0",
                    true
                ).get(10, TimeUnit.SECONDS);

                assertThat(firstFrame.get(10, TimeUnit.SECONDS)).startsWith("ERROR\n");
            } finally {
                socket.abort();
            }
        }
    }

    private void deleteMember(long memberId) {
        sessionRepository.deleteById(memberId);
        memberRepository.deleteById(memberId);
    }

    private String websocketUrl() {
        return "ws://localhost:" + port + "/ws";
    }
}
