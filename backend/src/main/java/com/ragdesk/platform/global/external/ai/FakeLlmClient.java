package com.ragdesk.platform.global.external.ai;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

// 로컬·테스트용 가짜 LLM. 외부 호출 없이 정해진 답변을 돌려줌
// 답 모양은 #44 PromptBuilder가 요구하는 JSON: 첫 자료를 근거로 인용해 로컬에서도 ANSWERED가 나오게 함
@Component
@Profile({"local", "test"})
public class FakeLlmClient implements LlmClient {

    public static final String ANSWER = "[Fake 답변] 등록된 자료를 바탕으로 한 테스트 답변입니다.";

    // PromptBuilder의 자료 태그 <자료 id="12" ...>에서 id를 찾음
    private static final Pattern FIRST_CHUNK_ID = Pattern.compile("<자료 id=\"(\\d+)\"");

    // #81 QuestionRewriter의 현재 질문 태그. 로컬에서는 고치지 않고 그대로 돌려줌
    private static final Pattern CURRENT_QUESTION = Pattern.compile("<현재질문>\n(.*)\n</현재질문>$", Pattern.DOTALL);

    @Override
    public String complete(String systemPrompt, String userPrompt) {
        Matcher q = CURRENT_QUESTION.matcher(userPrompt);
        if (q.find()) {
            return new JsonMapper().writeValueAsString(Map.of("question", q.group(1)));
        }
        Matcher m = FIRST_CHUNK_ID.matcher(userPrompt);
        if (!m.find()) {
            return "{\"answer\": \"\", \"citedChunkIds\": []}"; // 자료가 없으면 "모른다"
        }
        return "{\"answer\": \"" + ANSWER + "\", \"citedChunkIds\": [" + m.group(1) + "]}";
    }

}
