package com.ragdesk.platform.support.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.auth.DevLoginFilter;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class SupportStompConnectionTest {

    @LocalServerPort
    private int port;

    @MockitoBean
    private AccountService accountService;

    @Test
    void connectsWithUserAuthenticatedDuringTheHandshake() throws Exception {
        var handshakeHeaders = new WebSocketHttpHeaders();
        handshakeHeaders.set(DevLoginFilter.USER_ID_HEADER, "1");
        handshakeHeaders.set(DevLoginFilter.ROLE_HEADER, "CLIENT");

        var client = new WebSocketStompClient(new StandardWebSocketClient());
        StompSession session = null;

        try {
            session = client.connectAsync(
                websocketUrl(),
                handshakeHeaders,
                new StompSessionHandlerAdapter() {}
            ).get(10, TimeUnit.SECONDS);

            assertThat(session.isConnected()).isTrue();
            verify(accountService).requireActiveMember(new LoginUser(1L, Role.CLIENT));
        } finally {
            if (session != null && session.isConnected()) {
                session.disconnect();
            }
            client.stop();
        }
    }

    @Test
    void rejectsHandshakeWithoutAuthentication() {
        try (var client = HttpClient.newHttpClient()) {
            var connection = client.newWebSocketBuilder()
                .subprotocols("v12.stomp")
                .buildAsync(URI.create(websocketUrl()), new WebSocket.Listener() {});

            assertThatThrownBy(() -> connection.get(10, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOfSatisfying(WebSocketHandshakeException.class, exception ->
                    assertThat(exception.getResponse().statusCode()).isEqualTo(401)
                );
        }
    }

    private String websocketUrl() {
        return "ws://localhost:" + port + "/ws";
    }
}
