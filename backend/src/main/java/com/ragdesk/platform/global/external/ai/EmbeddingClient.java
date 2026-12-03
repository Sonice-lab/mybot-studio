package com.ragdesk.platform.global.external.ai;

import java.util.List;

// 임베딩(문장 → 숫자 벡터) 호출 약속. 제공자·모델은 미확정(C-01)
// 쓰는 곳: 청크 임베딩 생성(knowledge), 질문 임베딩 후 코사인 검색(chatbot)
public interface EmbeddingClient {

    // texts 순서대로 같은 길이의 벡터를 돌려줌. 여러 청크를 한 번에 보내 호출 횟수를 줄이기 위해 목록으로 받음
    List<float[]> embed(List<String> texts);

    // 임베딩 캐시·저장 벡터를 모델별로 구분하는 식별값. 모델이 바뀌면 기존 벡터와 섞어 쓰면 안 됨
    String modelId();

}
