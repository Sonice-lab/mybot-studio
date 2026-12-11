package com.ragdesk.platform.global.external.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class FakeEmbeddingClientTest {

    private final FakeEmbeddingClient client = new FakeEmbeddingClient();

    // 같은 문장은 같은 벡터, 다른 문장은 다른 벡터 → 코사인 검색 순위 테스트에 쓸 수 있음
    @Test
    void sameTextSameVectorDifferentTextDifferentVector() {
        List<float[]> vectors = client.embedDocuments(List.of("환불 규정", "환불 규정", "배송 안내"));

        assertThat(vectors).hasSize(3).allSatisfy(v -> assertThat(v).hasSize(FakeEmbeddingClient.DIMENSION));
        assertThat(vectors.get(0)).containsExactly(vectors.get(1));
        assertThat(vectors.get(0)).isNotEqualTo(vectors.get(2));
    }

    // 같은 문장이면 질문용·문서용 벡터가 같음 → 검색 테스트에서 같은 문장 청크가 1등으로 나옴 (Fake에서만, 실제 Voyage는 다름)
    @Test
    void queryAndDocumentGiveSameVectorForSameText() {
        float[] query = client.embedQuery("환불 규정");
        float[] document = client.embedDocuments(List.of("환불 규정")).get(0);

        assertThat(query).containsExactly(document);
    }

}
