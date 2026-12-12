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
}
