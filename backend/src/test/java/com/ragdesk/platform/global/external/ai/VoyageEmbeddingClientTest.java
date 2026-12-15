package com.ragdesk.platform.global.external.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.SocketTimeoutException;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

// 실제 Voyage 호출 없이 응답 JSON 예시로 확인 (공식 문서의 응답 모양)
class VoyageEmbeddingClientTest {

    private static final String KEY = "test-key";

    private MockRestServiceServer server;
    private VoyageEmbeddingClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new VoyageEmbeddingClient(builder, KEY);
    }

    // data 순서가 섞여 와도 index대로 돌려줌. 문서용 input_type, 키는 Bearer 헤더로
    @Test
    void 문서_임베딩은_document로_보내고_index_순서로_돌려준다() {
        server.expect(requestTo(VoyageEmbeddingClient.URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer " + KEY))
                .andExpect(jsonPath("$.model").value("voyage-4"))
                .andExpect(jsonPath("$.input_type").value("document"))
                .andExpect(jsonPath("$.output_dimension").value(1024))
                .andExpect(jsonPath("$.input.length()").value(2))
                .andRespond(withSuccess("""
                        {"object":"list","data":[
                          {"object":"embedding","embedding":[0.3,0.4],"index":1},
                          {"object":"embedding","embedding":[0.1,0.2],"index":0}],
                         "model":"voyage-4","usage":{"total_tokens":10}}
                        """, MediaType.APPLICATION_JSON));

        List<float[]> vectors = client.embedDocuments(List.of("가", "나"));

        assertThat(vectors).containsExactly(new float[] {0.1f, 0.2f}, new float[] {0.3f, 0.4f});
        server.verify();
    }

    @Test
    void 질문_임베딩은_query로_보낸다() {
        server.expect(jsonPath("$.input_type").value("query"))
                .andRespond(withSuccess("""
                        {"data":[{"embedding":[0.5,0.6],"index":0}],"model":"voyage-4"}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.embedQuery("환불 기간은?")).containsExactly(0.5f, 0.6f);
        assertThat(client.modelId()).isEqualTo("voyage-4");
        assertThat(client.dimension()).isEqualTo(1024);
    }

    // 개수 한도를 넘으면 나눠 보내고, 결과는 입력 순서 그대로 이어 붙임
    @Test
    void 한도를_넘으면_나눠_보낸다() {
        List<String> texts = Collections.nCopies(VoyageEmbeddingClient.MAX_BATCH_TEXTS + 1, "문장");
        server.expect(jsonPath("$.input.length()").value(VoyageEmbeddingClient.MAX_BATCH_TEXTS))
                .andRespond(withSuccess(response(VoyageEmbeddingClient.MAX_BATCH_TEXTS), MediaType.APPLICATION_JSON));
        server.expect(jsonPath("$.input.length()").value(1))
                .andRespond(withSuccess(response(1), MediaType.APPLICATION_JSON));

        assertThat(client.embedDocuments(texts)).hasSize(texts.size());
        server.verify();
    }

    @Test
    void 글자_수_한도로도_나눈다() {
        String half = "가".repeat(VoyageEmbeddingClient.MAX_BATCH_CHARS / 2 + 1);

        assertThat(VoyageEmbeddingClient.batches(List.of(half, half, "짧은 글")))
                .extracting(List::size)
                .containsExactly(1, 2);
        assertThat(VoyageEmbeddingClient.batches(List.of())).isEmpty();
    }

    @Test
    void 빈_목록은_호출하지_않는다() {
        assertThat(client.embedDocuments(List.of())).isEmpty();
        server.verify(); // 기대한 요청이 없음 = 호출 0번
    }

    @Test
    void 시간_초과면_예외() {
        server.expect(requestTo(VoyageEmbeddingClient.URL)).andRespond(withException(new SocketTimeoutException("timeout")));

        assertThatThrownBy(() -> client.embedQuery("질문")).isInstanceOf(IllegalStateException.class);
    }

    // 오류 응답이면 예외. 메시지에 키·입력 원문이 없어야 함
    @Test
    void 오류_응답이면_키와_원문_없이_예외() {
        server.expect(times(1), requestTo(VoyageEmbeddingClient.URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        server.expect(times(1), requestTo(VoyageEmbeddingClient.URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(times(1), requestTo(VoyageEmbeddingClient.URL)).andRespond(withServerError());

        for (int status : new int[] {401, 429, 500}) {
            assertThatThrownBy(() -> client.embedQuery("비밀 질문"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(String.valueOf(status))
                    .hasMessageNotContaining(KEY)
                    .hasMessageNotContaining("비밀 질문");
        }
    }

    @Test
    void 응답_개수가_다르면_예외() {
        server.expect(requestTo(VoyageEmbeddingClient.URL))
                .andRespond(withSuccess(response(1), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.embedDocuments(List.of("가", "나"))).isInstanceOf(IllegalStateException.class);
    }

    // 키가 없어도 객체는 만들어짐(prod 기동 유지), 호출하면 예외
    @Test
    void 키가_없으면_호출_때_예외() {
        VoyageEmbeddingClient noKey = new VoyageEmbeddingClient(RestClient.builder(), "");

        assertThatThrownBy(() -> noKey.embedQuery("질문"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("VOYAGE_API_KEY");
    }

    private static String response(int count) {
        StringBuilder data = new StringBuilder();
        for (int i = 0; i < count; i++) {
            data.append(i == 0 ? "" : ",").append("{\"embedding\":[0.1,0.2],\"index\":").append(i).append('}');
        }
        return "{\"data\":[" + data + "],\"model\":\"voyage-4\"}";
    }
}
