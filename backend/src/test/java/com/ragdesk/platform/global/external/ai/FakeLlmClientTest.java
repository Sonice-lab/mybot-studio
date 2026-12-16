package com.ragdesk.platform.global.external.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FakeLlmClientTest {

    private final FakeLlmClient client = new FakeLlmClient();

    // 첫 자료 id를 인용한 JSON, 같은 입력이면 같은 출력
    @Test
    void 첫_자료를_인용한_JSON을_돌려준다() {
        String prompt = "<자료 id=\"12\" 쪽=\"1-1\" 제목=\"\">\n본문\n</자료>\n\n<자료 id=\"13\" 쪽=\"2-2\" 제목=\"\">\n본문2\n</자료>";

        String answer = client.complete("system", prompt);

        assertThat(answer).isEqualTo("{\"answer\": \"" + FakeLlmClient.ANSWER + "\", \"citedChunkIds\": [12]}");
        assertThat(client.complete("system", prompt)).isEqualTo(answer);
    }

    @Test
    void 자료가_없으면_빈_답() {
        assertThat(client.complete("system", "<질문>\n안녕\n</질문>"))
                .isEqualTo("{\"answer\": \"\", \"citedChunkIds\": []}");
    }

    // #81 재구성 프롬프트면 현재 질문을 JSON으로 (따옴표·줄바꿈이 있어도 올바른 JSON)
    @Test
    void 재구성_프롬프트면_현재_질문을_그대로() {
        String prompt = "<이전대화>\n방문자: 반품?\n챗봇: 7일\n</이전대화>\n\n<현재질문>\n\"교환\"은\n되나요?\n</현재질문>";

        assertThat(client.complete("system", prompt)).isEqualTo("{\"question\":\"\\\"교환\\\"은\\n되나요?\"}");
    }
}
