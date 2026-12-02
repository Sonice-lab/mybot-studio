package com.ragdesk.platform.global.external.ai;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

// 로컬·테스트용 가짜 LLM. 외부 호출 없이 정해진 답변을 돌려줌
@Component
@Profile({"local", "test"})
public class FakeLlmClient implements LlmClient {

    public static final String ANSWER = "[Fake 답변] 등록된 자료를 바탕으로 한 테스트 답변입니다.";

    @Override
    public String complete(String systemPrompt, String userPrompt) {
        return ANSWER;
    }

}
