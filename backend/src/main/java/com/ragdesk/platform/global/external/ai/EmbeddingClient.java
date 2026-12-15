package com.ragdesk.platform.global.external.ai;

import java.util.List;

// 임베딩(문장 → 숫자 벡터) 호출 약속. 제공자: Voyage voyage-4로 결정(#12)
// 쓰는 곳: 청크 임베딩 생성(knowledge), 질문 임베딩 후 코사인 검색(chatbot)
public interface EmbeddingClient {

    //청크 저장용
    List<float[]> embedDocuments(List<String> texts);

    //방문자 질문 검색용
    float[] embedQuery(String text);

    // 임베딩 캐시·저장 벡터를 모델별로 구분하는 식별값. 모델이 바뀌면 기존 벡터와 섞어 쓰면 안 됨
    String modelId();

    // 돌려주는 벡터 길이. 지식 버전에 기록해 두고 저장·검색 때 같은지 확인
    int dimension();

}
