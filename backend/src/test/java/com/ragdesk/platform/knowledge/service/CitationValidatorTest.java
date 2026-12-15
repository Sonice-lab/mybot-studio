package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;

// LLM 답 검사 (Spring 없음). AC-17
class CitationValidatorTest {

    private static final Set<Long> GIVEN = Set.of(1L, 2L, 3L);

    @Test
    void 준_청크를_인용한_답은_통과한다() {
        CitationValidator.Result r = CitationValidator.validate("{\"answer\":\" 7일 이내입니다. \",\"citedChunkIds\":[2]}", GIVEN);

        assertThat(r.valid()).isTrue();
        assertThat(r.answer()).isEqualTo("7일 이내입니다.");
        assertThat(r.citedChunkIds()).containsExactly(2L);
    }

    @Test
    void 코드블록으로_감싼_JSON도_읽는다() {
        assertThat(CitationValidator.validate("```json\n{\"answer\":\"네\",\"citedChunkIds\":[1]}\n```", GIVEN).valid()).isTrue();
    }

    // 다른 고객 청크나 없는 청크 id를 근거라고 함
    @Test
    void 주지_않은_id를_인용하면_실패() {
        assertThat(CitationValidator.validate("{\"answer\":\"네\",\"citedChunkIds\":[1,99]}", GIVEN).reason())
                .isEqualTo(CitationValidator.INVALID_CITATION);
    }

    // 근거 없이 지어낸 답 (인용 없음)
    @Test
    void 인용이_없으면_실패() {
        assertThat(CitationValidator.validate("{\"answer\":\"아마 30일입니다\",\"citedChunkIds\":[]}", GIVEN).reason())
                .isEqualTo(CitationValidator.NO_CITATION);
    }

    @Test
    void 빈_답이면_실패() {
        assertThat(CitationValidator.validate("{\"answer\":\"  \",\"citedChunkIds\":[]}", GIVEN).reason())
                .isEqualTo(CitationValidator.EMPTY_ANSWER);
    }

    @Test
    void JSON이_아니거나_모양이_다르면_실패() {
        assertThat(CitationValidator.validate("그냥 글로 답함", GIVEN).reason()).isEqualTo(CitationValidator.INVALID_OUTPUT);
        assertThat(CitationValidator.validate("{\"answer\":\"네\"}", GIVEN).reason()).isEqualTo(CitationValidator.INVALID_OUTPUT);
        assertThat(CitationValidator.validate("{\"answer\":\"네\",\"citedChunkIds\":[\"1\"]}", GIVEN).reason())
                .isEqualTo(CitationValidator.INVALID_OUTPUT);
        assertThat(CitationValidator.validate(null, GIVEN).reason()).isEqualTo(CitationValidator.INVALID_OUTPUT);
    }
}
