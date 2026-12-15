package com.ragdesk.platform.global.external.ai;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

// 운영용 실제 임베딩: Voyage AI voyage-4 (#12). 사양: https://docs.voyageai.com/reference/embeddings-api
// 실패·30초 초과·401·429·5xx는 예외. 예외 메시지에 키·입력 원문을 넣지 않음
@Component
@Profile("prod")
public class VoyageEmbeddingClient implements EmbeddingClient {

    static final String URL = "https://api.voyageai.com/v1/embeddings";
    static final String MODEL = "voyage-4";
    static final int DIMENSION = 1024; // 공식 기본값이지만 요청에 명시해 고정
    // 공식 한도: 요청당 1,000개·320K 토큰. 토큰 수는 미리 셀 수 없어 글자 수로 넉넉히 자름
    // shortcut: 글자당 3토큰 이하라고 가정(100K자 ≤ 300K토큰), 400(토큰 초과)이 나오면 MAX_BATCH_CHARS를 줄이기
    static final int MAX_BATCH_TEXTS = 128;
    static final int MAX_BATCH_CHARS = 100_000;
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final RestClient restClient;
    private final boolean keyMissing;

    @Autowired
    public VoyageEmbeddingClient(@Value("${VOYAGE_API_KEY:}") String apiKey) {
        this(RestClient.builder().requestFactory(timeoutFactory()), apiKey);
    }

    // 테스트가 MockRestServiceServer를 붙인 builder를 넣음
    VoyageEmbeddingClient(RestClient.Builder builder, String apiKey) {
        // 키가 없어도 기동은 됨 (prod 프로필 테스트·키 없는 서버). 실제 호출 때 예외
        this.keyMissing = apiKey == null || apiKey.isBlank();
        this.restClient = builder
                .baseUrl(URL)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {
                    throw new IllegalStateException("Voyage 임베딩 호출 실패: HTTP " + response.getStatusCode().value());
                })
                .build();
    }

    @Override
    public List<float[]> embedDocuments(List<String> texts) {
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (List<String> batch : batches(texts)) {
            vectors.addAll(call(batch, "document"));
        }
        return vectors;
    }

    @Override
    public float[] embedQuery(String text) {
        return call(List.of(text), "query").get(0);
    }

    @Override
    public String modelId() {
        return MODEL;
    }

    @Override
    public int dimension() {
        return DIMENSION;
    }

    // 개수·글자 수 한도 안에서 순서대로 나눔. 글 하나가 한도를 넘으면 혼자 한 묶음 (Voyage가 잘라서 처리)
    static List<List<String>> batches(List<String> texts) {
        List<List<String>> result = new ArrayList<>();
        List<String> current = new ArrayList<>();
        int chars = 0;
        for (String text : texts) {
            if (!current.isEmpty() && (current.size() == MAX_BATCH_TEXTS || chars + text.length() > MAX_BATCH_CHARS)) {
                result.add(current);
                current = new ArrayList<>();
                chars = 0;
            }
            current.add(text);
            chars += text.length();
        }
        if (!current.isEmpty()) {
            result.add(current);
        }
        return result;
    }

    private List<float[]> call(List<String> input, String inputType) {
        if (keyMissing) {
            throw new IllegalStateException("VOYAGE_API_KEY가 설정되지 않았습니다");
        }
        Response response;
        try {
            response = restClient.post()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("input", input, "model", MODEL, "input_type", inputType, "output_dimension", DIMENSION))
                    .retrieve()
                    .body(Response.class);
        } catch (RestClientException e) { // 연결 실패·시간 초과·응답 해석 실패
            throw new IllegalStateException("Voyage 임베딩 호출 실패: " + e.getClass().getSimpleName(), e);
        }
        if (response == null || response.data() == null || response.data().size() != input.size()) {
            throw new IllegalStateException("Voyage 임베딩 응답 개수가 요청과 다릅니다");
        }
        // 문서에 data 순서 보장이 없어 index로 제자리에 넣음
        float[][] vectors = new float[input.size()][];
        for (Item item : response.data()) {
            if (item.index() < 0 || item.index() >= vectors.length || vectors[item.index()] != null) {
                throw new IllegalStateException("Voyage 임베딩 응답 index가 잘못되었습니다");
            }
            vectors[item.index()] = item.embedding();
        }
        if (Arrays.stream(vectors).anyMatch(Objects::isNull)) {
            throw new IllegalStateException("Voyage 임베딩 응답에 빈 벡터가 있습니다");
        }
        return Arrays.asList(vectors);
    }

    private static JdkClientHttpRequestFactory timeoutFactory() {
        JdkClientHttpRequestFactory factory =
                new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(TIMEOUT).build());
        factory.setReadTimeout(TIMEOUT);
        return factory;
    }

    record Response(List<Item> data) {}

    record Item(float[] embedding, int index) {}
}
