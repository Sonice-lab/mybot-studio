package com.ragdesk.platform.knowledge.embedding;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

// 임베딩 벡터(float[]) ↔ chunks.embedding BLOB(byte[]) 변환. float32 리틀엔디언, 길이 = 차원×4
// (상세설계 7장은 "byte order 고정"만 정함 → x86·대부분 라이브러리 기본인 리틀엔디언으로 고정)
public final class EmbeddingCodec {

    private static final ByteOrder ORDER = ByteOrder.LITTLE_ENDIAN;

    // 필드 없는 static 도구 모음이라 new로 만들 필요 없음 → 생성자를 막음
    private EmbeddingCodec() {}

    public static byte[] toBytes(float[] vector) {
        // 1) 빈 벡터는 검색에 쓸 수 없음
        if (vector == null || vector.length == 0) {
            throw new IllegalArgumentException("임베딩 벡터가 비어 있습니다.");
        }
        // 2) NaN·무한대가 하나라도 있으면 코사인 점수 전체가 망가짐
        double sumOfSquares = 0;
        for (float v : vector) {
            if (!Float.isFinite(v)) {
                throw new IllegalArgumentException("임베딩 벡터에 NaN 또는 무한대가 있습니다.");
            }
            sumOfSquares += (double) v * v;
        }
        // 3) 0벡터는 길이가 0이라 코사인 계산에서 0으로 나누게 됨
        if (sumOfSquares == 0) {
            throw new IllegalArgumentException("임베딩 벡터가 0벡터입니다.");
        }
        // 4) float 1개 = 4바이트, 정해진 순서로 차례대로 기록
        ByteBuffer buffer = ByteBuffer.allocate(vector.length * Float.BYTES).order(ORDER);
        for (float v : vector) {
            buffer.putFloat(v);
        }
        return buffer.array();
    }

    public static float[] toFloats(byte[] bytes) {
        // 1) 4의 배수가 아니면 중간이 잘린 깨진 데이터
        if (bytes == null || bytes.length == 0 || bytes.length % Float.BYTES != 0) {
            throw new IllegalArgumentException("임베딩 바이트 길이가 올바르지 않습니다.");
        }
        // 2) toBytes와 같은 순서로 읽어야 원래 숫자로 돌아옴
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ORDER);
        float[] vector = new float[bytes.length / Float.BYTES];
        for (int i = 0; i < vector.length; i++) {
            vector[i] = buffer.getFloat();
        }
        return vector;
    }
}
