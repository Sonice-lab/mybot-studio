package com.ragdesk.platform.global.external.ai;

// 챗봇 에이전트(LLM) 호출 약속. 키: ANTHROPIC_API_KEY, 제공자: Anthropic claude-haiku-5-5로 결정(#12)
// 쓰는 곳: 방문자 질문 답변 생성, 후속 질문을 독립 검색 질문으로 재구성
// 근거 청크·인용 ID 검증·토큰 차감은 호출하는 쪽(chatbot·knowledge)이 처리하고, 여기서는 텍스트만 주고받음
// 실제 구현은 개별 호출 30초 제한을 지키고, 실패·시간 초과·거절·잘린 답은 예외로 알림 (docs/architecture.md 8.2)
public interface LlmClient {

    // systemPrompt: 역할·규칙(자료 속 지시 무시 등), userPrompt: 질문 + 검색된 근거 청크
    String complete(String systemPrompt, String userPrompt);

}
