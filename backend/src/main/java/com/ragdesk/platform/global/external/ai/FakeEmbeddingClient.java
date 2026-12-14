package com.ragdesk.platform.global.external.ai;

import java.util.List;
import java.util.Random;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

// 로컬·테스트용 가짜 임베딩. 같은 문장은 항상 같은 벡터, 다른 문장은 다른 벡터를 돌려줌
// (모든 문장에 같은 벡터를 주면 코사인 검색 순위를 테스트할 수 없어서 문장으로 난수 시드를 만듦)
@Component
@Profile({"local", "test"})
public class FakeEmbeddingClient implements EmbeddingClient {

    public static final int DIMENSION = 16;

    @Override
    public List<float[]> embedDocuments(List<String> texts) {
        return texts.stream().map(FakeEmbeddingClient::vectorOf).toList();
    }

    @Override
    public float[] embedQuery(String text) {
        return vectorOf(text);
    }

    @Override
    public String modelId() {
        return "fake-embedding-" + DIMENSION;
    }

    @Override
    public int dimension() {
        return DIMENSION;
    }

    private static float[] vectorOf(String text) {
        Random random = new Random(text.hashCode());
        float[] vector = new float[DIMENSION];
        for (int i = 0; i < DIMENSION; i++) {
            vector[i] = random.nextFloat() * 2 - 1;
        }
        return vector;
    }

}
