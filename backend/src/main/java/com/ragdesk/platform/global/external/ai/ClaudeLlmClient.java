package com.ragdesk.platform.global.external.ai;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

// 운영용 실제 답변 LLM: Anthropic Messages API, claude-haiku-5-5 (#12). 새 의존성 없이 RestClient
// 사양: https://platform.claude.com/docs/en/api/messages/create , /api/errors , /api/versioning
// 실패·30초 초과·401·429·529·5xx·거절(refusal)·잘림(max_tokens)은 예외. 메시지에 키·프롬프트 원문을 넣지 않음
// 재시도 없음: 방문자가 기다리는 30초 안에서 재시도하면 시간만 늘어남 → 호출한 쪽이 ERROR로 처리
@Component
@Profile("prod")
public class ClaudeLlmClient implements LlmClient {

    static final String URL = "https://api.anthropic.com/v1/messages";
    static final String API_VERSION = "2026-10-21";
    static final String MODEL = "claude-haiku-5-5";
    // 생각(thinking)도 max_tokens 안에서 씀. 답 JSON은 수백 토큰 → effort low와 함께 넉넉히
    static final int MAX_TOKENS = 2048;
    // 짧은 근거 답변이라 깊게 생각할 필요 없음 + 30초 제한 (Haiku 5.5 기본은 medium)
    static final String EFFORT = "low";
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final RestClient restClient;
    private final boolean keyMissing;

    @Autowired
    public ClaudeLlmClient(@Value("${ANTHROPIC_API_KEY:}") String apiKey) {
        this(RestClient.builder().requestFactory(timeoutFactory()), apiKey);
    }

    // 테스트가 MockRestServiceServer를 붙인 builder를 넣음
    ClaudeLlmClient(RestClient.Builder builder, String apiKey) {
        // 키가 없어도 기동은 됨 (prod 프로필 테스트·키 없는 서버). 실제 호출 때 예외
        this.keyMissing = apiKey == null || apiKey.isBlank();
        this.restClient = builder
                .baseUrl(URL)
                .defaultHeader("x-api-key", apiKey)
                .defaultHeader("anthropic-version", API_VERSION)
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {
                    // request-id는 비밀이 아니고 Anthropic 문의 때 필요해 남김
                    throw new IllegalStateException("Claude 호출 실패: HTTP " + response.getStatusCode().value()
                            + " (request-id " + response.getHeaders().getFirst("request-id") + ")");
                })
                .build();
    }

    @Override
    public String complete(String systemPrompt, String userPrompt) {
        if (keyMissing) {
            throw new IllegalStateException("ANTHROPIC_API_KEY가 설정되지 않았습니다");
        }
        JsonNode response;
        try {
            response = restClient.post()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "model", MODEL,
                            "max_tokens", MAX_TOKENS,
                            "system", systemPrompt,
                            "messages", List.of(Map.of("role", "user", "content", userPrompt)),
                            "output_config", Map.of("effort", EFFORT)))
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientException e) { // 연결 실패·시간 초과·응답 해석 실패
            throw new IllegalStateException("Claude 호출 실패: " + e.getClass().getSimpleName(), e);
        }
        if (response == null) {
            throw new IllegalStateException("Claude 응답이 비어 있습니다");
        }
        // refusal(안전 거절, Haiku는 서버 대체 모델 없음)·max_tokens(잘린 답)는 정상 답으로 쓰지 않음
        String stopReason = response.path("stop_reason").asString();
        if ("refusal".equals(stopReason) || "max_tokens".equals(stopReason)) {
            throw new IllegalStateException("Claude 응답 중단: " + stopReason);
        }
        // 생각(thinking) 블록이 앞에 올 수 있어 순서가 아니라 type으로 text만 모음
        StringBuilder text = new StringBuilder();
        for (JsonNode block : response.path("content")) {
            if ("text".equals(block.path("type").asString())) {
                text.append(block.path("text").asString());
            }
        }
        return text.toString();
    }

    private static JdkClientHttpRequestFactory timeoutFactory() {
        JdkClientHttpRequestFactory factory =
                new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(TIMEOUT).build());
        factory.setReadTimeout(TIMEOUT);
        return factory;
    }
}
