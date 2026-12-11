package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.ragdesk.platform.global.external.ai.FakeLlmClient;
import com.ragdesk.platform.global.external.ai.LlmClient;
import com.ragdesk.platform.knowledge.service.HybridRetriever.RetrievedChunk;
import com.ragdesk.platform.knowledge.service.HybridRetriever.SearchResult;
import com.ragdesk.platform.knowledge.service.RagAnswerService.Outcome;
import com.ragdesk.platform.knowledge.service.RagAnswerService.RagAnswer;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

// 답변 흐름 (#44 RagAnswerService). 검색과 LLM은 가짜(Mock)로 → Spring·DB 없이 빠르게. AC-17
class RagAnswerServiceTest {

    private static final Long VERSION = 1L;
    private static final String QUESTION = "환불 기간은?";
    private static final SearchResult FOUND = new SearchResult(List.of(
            new RetrievedChunk(10L, "제3조", "환불은 7일 이내", 3, 3, 0.03),
            new RetrievedChunk(11L, "제4조", "교환은 14일 이내", 4, 5, 0.02)), true);

    private final HybridRetriever retriever = mock(HybridRetriever.class);
    private final LlmClient llm = mock(LlmClient.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<LlmClient> llmProvider = mock(ObjectProvider.class);
    private final RagAnswerService service = new RagAnswerService(retriever, llmProvider);

    @BeforeEach
    void setUp() {
        given(llmProvider.getIfAvailable()).willReturn(llm);
    }

    @Test
    void 근거를_인용한_답이면_ANSWERED와_쪽_번호() {
        given(retriever.search(VERSION, null, QUESTION)).willReturn(FOUND);
        given(llm.complete(anyString(), anyString())).willReturn("{\"answer\":\"7일 이내입니다.\",\"citedChunkIds\":[10]}");

        RagAnswer result = service.answer(VERSION, null, QUESTION);

        assertThat(result.outcome()).isEqualTo(Outcome.ANSWERED);
        assertThat(result.answer()).isEqualTo("7일 이내입니다.");
        assertThat(result.citations()).containsExactly(new RagAnswerService.Citation(10L, 3, 3));
    }

    @Test
    void 근거가_부족하면_LLM을_부르지_않고_FALLBACK() {
        given(retriever.search(VERSION, null, QUESTION)).willReturn(new SearchResult(FOUND.chunks(), false));

        RagAnswer result = service.answer(VERSION, null, QUESTION);

        assertThat(result.outcome()).isEqualTo(Outcome.FALLBACK);
        assertThat(result.reason()).isEqualTo(RagAnswerService.INSUFFICIENT_EVIDENCE);
        verifyNoInteractions(llm);
    }

    // AC-17: LLM이 준 적 없는 청크 id를 인용
    @Test
    void 받지_않은_청크를_인용하면_FALLBACK() {
        given(retriever.search(VERSION, null, QUESTION)).willReturn(FOUND);
        given(llm.complete(anyString(), anyString())).willReturn("{\"answer\":\"7일입니다.\",\"citedChunkIds\":[999]}");

        assertFallback(CitationValidator.INVALID_CITATION);
    }

    // AC-17: 근거 없이 지어낸 답 (인용 없이 그럴듯한 답) — 인용 검사로 잡을 수 있는 범위
    @Test
    void 근거_없이_지어낸_답은_FALLBACK() {
        given(retriever.search(VERSION, null, QUESTION)).willReturn(FOUND);
        given(llm.complete(anyString(), anyString())).willReturn("{\"answer\":\"환불은 30일까지 됩니다.\",\"citedChunkIds\":[]}");

        assertFallback(CitationValidator.NO_CITATION);
    }

    // AC-17: LLM 오류·시간 초과
    @Test
    void LLM_오류면_ERROR() {
        given(retriever.search(VERSION, null, QUESTION)).willReturn(FOUND);
        given(llm.complete(anyString(), anyString())).willThrow(new IllegalStateException("timeout"));

        RagAnswer result = service.answer(VERSION, null, QUESTION);

        assertThat(result.outcome()).isEqualTo(Outcome.ERROR);
        assertThat(result.reason()).isEqualTo(RagAnswerService.LLM_ERROR);
    }

    @Test
    void 검색이_실패하면_ERROR() {
        given(retriever.search(VERSION, null, QUESTION)).willThrow(new IllegalStateException("EmbeddingClient 구현이 없습니다"));

        RagAnswer result = service.answer(VERSION, null, QUESTION);

        assertThat(result.outcome()).isEqualTo(Outcome.ERROR);
        assertThat(result.reason()).isEqualTo(RagAnswerService.SEARCH_ERROR);
        verifyNoInteractions(llm);
    }

    @Test
    void LLM_구현이_없으면_ERROR() {
        given(retriever.search(VERSION, null, QUESTION)).willReturn(FOUND);
        given(llmProvider.getIfAvailable()).willReturn(null);

        assertThat(service.answer(VERSION, null, QUESTION).reason()).isEqualTo(RagAnswerService.LLM_NOT_READY);
    }

    // 진짜 FakeLlmClient(로컬·테스트용) + 실제 PromptBuilder·CitationValidator 조합 → 로컬에서도 ANSWERED
    @Test
    void 로컬_Fake_LLM이면_ANSWERED() {
        given(retriever.search(VERSION, null, QUESTION)).willReturn(FOUND);
        given(llmProvider.getIfAvailable()).willReturn(new FakeLlmClient());

        RagAnswer result = service.answer(VERSION, null, QUESTION);

        assertThat(result.outcome()).isEqualTo(Outcome.ANSWERED);
        assertThat(result.answer()).isEqualTo(FakeLlmClient.ANSWER);
        assertThat(result.citations()).extracting(RagAnswerService.Citation::chunkId).containsExactly(10L);
    }

    private void assertFallback(String reason) {
        RagAnswer result = service.answer(VERSION, null, QUESTION);

        assertThat(result.outcome()).isEqualTo(Outcome.FALLBACK);
        assertThat(result.reason()).isEqualTo(reason);
        assertThat(result.answer()).isNull(); // 믿을 수 없는 답은 밖으로 내보내지 않음
    }
}
