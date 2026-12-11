package com.ragdesk.platform.knowledge.embedding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

// Spring·DB 없이 값만 넣고 결과를 보는 순수 단위 테스트 (Docker 불필요)
class EmbeddingCodecTest {

    // 바이트로 바꿨다가 되돌리면 원래 숫자 그대로
    @Test
    void roundTripKeepsValues() {
        float[] vector = {0.5f, -1.25f, 3f};

        assertThat(EmbeddingCodec.toFloats(EmbeddingCodec.toBytes(vector))).containsExactly(vector);
    }

    // BLOB 길이 = 차원 × 4
    @Test
    void bytesLengthIsDimensionTimesFour() {
        float[] vector = new float[16];
        vector[0] = 1f;

        assertThat(EmbeddingCodec.toBytes(vector)).hasSize(64);
    }

    @Test
    void rejectsNaNAndInfinity() {
        assertThatThrownBy(() -> EmbeddingCodec.toBytes(new float[] {1f, Float.NaN}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EmbeddingCodec.toBytes(new float[] {Float.POSITIVE_INFINITY}))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsZeroVector() {
        assertThatThrownBy(() -> EmbeddingCodec.toBytes(new float[16]))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // 4의 배수가 아닌 길이 = 잘린 데이터
    @Test
    void rejectsBrokenBytes() {
        assertThatThrownBy(() -> EmbeddingCodec.toFloats(new byte[5]))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // 1.0f = 0x3F800000 → 리틀엔디언이면 작은 자리부터 00 00 80 3F
    @Test
    void fixedByteOrder() {
        assertThat(EmbeddingCodec.toBytes(new float[] {1f}))
                .containsExactly((byte) 0x00, (byte) 0x00, (byte) 0x80, (byte) 0x3F);
    }
}
