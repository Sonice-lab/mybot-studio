package com.ragdesk.platform.global.external.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withRawStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.SocketTimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

// 실제 Claude 호출 없이 응답 JSON 예시로 확인 (공식 문서의 응답 모양)
class ClaudeLlmClientTest {

    private static final String KEY = "test-key";
    private static final String SYSTEM = "규칙";
    private static final String USER = "비밀 질문";

    private MockRestServiceServer server;
    private ClaudeLlmClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new ClaudeLlmClient(builder, KEY);
    }

    // 헤더(x-api-key·anthropic-version)와 본문 모양. 샘플링 값(temperature 등)은 보내지 않음 (Haiku 5.5에서 400)
    @Test
    void 헤더와_본문을_사양대로_보낸다() {
        server.expect(requestTo(ClaudeLlmClient.URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-api-key", KEY))
                .andExpect(headerDoesNotExist(HttpHeaders.AUTHORIZATION))
                .andExpect(header("anthropic-version", "2026-10-21"))
                .andExpect(jsonPath("$.model").value("claude-haiku-5-5"))
                .andExpect(jsonPath("$.max_tokens").value(ClaudeLlmClient.MAX_TOKENS))
                .andExpect(jsonPath("$.system").value(SYSTEM))
                .andExpect(jsonPath("$.messages[0].role").value("user"))
                .andExpect(jsonPath("$.messages[0].content").value(USER))
                .andExpect(jsonPath("$.output_config.effort").value("low"))
                .andExpect(jsonPath("$.temperature").doesNotExist())
                .andExpect(jsonPath("$.thinking").doesNotExist())
                .andRespond(withSuccess(response("end_turn", "{\"type\":\"text\",\"text\":\"답\"}"), MediaType.APPLICATION_JSON));

        assertThat(client.complete(SYSTEM, USER)).isEqualTo("답");
        server.verify();
    }

    // 생각(thinking) 블록이 앞에 오고 text 블록이 여러 개여도 text만 이어 붙임
    @Test
    void thinking은_빼고_text_블록만_이어_붙인다() {
        server.expect(requestTo(ClaudeLlmClient.URL)).andRespond(withSuccess(response("end_turn",
                "{\"type\":\"thinking\",\"thinking\":\"\",\"signature\":\"sig\"},"
                        + "{\"type\":\"text\",\"text\":\"{\\\"answer\\\": \"},"
                        + "{\"type\":\"text\",\"text\":\"\\\"7일\\\"}\"}"), MediaType.APPLICATION_JSON));

        assertThat(client.complete(SYSTEM, USER)).isEqualTo("{\"answer\": \"7일\"}");
    }

    @Test
    void 거절이나_잘린_답은_예외() {
        server.expect(requestTo(ClaudeLlmClient.URL))
                .andRespond(withSuccess(response("refusal", ""), MediaType.APPLICATION_JSON));
        server.expect(requestTo(ClaudeLlmClient.URL))
                .andRespond(withSuccess(response("max_tokens", "{\"type\":\"text\",\"text\":\"{\\\"answer\\\": \\\"7\"}"),
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.complete(SYSTEM, USER)).hasMessageContaining("refusal");
        assertThatThrownBy(() -> client.complete(SYSTEM, USER)).hasMessageContaining("max_tokens");
    }

    @Test
    void 시간_초과면_예외() {
        server.expect(requestTo(ClaudeLlmClient.URL)).andRespond(withException(new SocketTimeoutException("timeout")));

        assertThatThrownBy(() -> client.complete(SYSTEM, USER)).isInstanceOf(IllegalStateException.class);
    }

    // 오류 응답이면 상태 숫자와 request-id만. 키·프롬프트 원문은 메시지에 없음
    @Test
    void 오류_응답이면_키와_원문_없이_예외() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("request-id", "req_test");
        for (HttpStatus status : new HttpStatus[] {HttpStatus.UNAUTHORIZED, HttpStatus.TOO_MANY_REQUESTS}) {
            server.expect(requestTo(ClaudeLlmClient.URL)).andRespond(withStatus(status).headers(headers));
        }
        server.expect(requestTo(ClaudeLlmClient.URL)).andRespond(withRawStatus(529));

        for (int status : new int[] {401, 429, 529}) {
            assertThatThrownBy(() -> client.complete(SYSTEM, USER))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("HTTP " + status)
                    .hasMessageNotContaining(KEY)
                    .hasMessageNotContaining(USER)
                    .hasMessageNotContaining(SYSTEM);
        }
    }

    // 키가 없어도 객체는 만들어짐(prod 기동 유지), 호출하면 예외
    @Test
    void 키가_없으면_호출_때_예외() {
        ClaudeLlmClient noKey = new ClaudeLlmClient(RestClient.builder(), "");

        assertThatThrownBy(() -> noKey.complete(SYSTEM, USER)).hasMessageContaining("ANTHROPIC_API_KEY");
    }

    private static String response(String stopReason, String content) {
        return "{\"id\":\"msg_1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-haiku-5-5\","
                + "\"content\":[" + content + "],\"stop_reason\":\"" + stopReason + "\",\"stop_details\":null,"
                + "\"usage\":{\"input_tokens\":10,\"output_tokens\":5}}";
    }
}
