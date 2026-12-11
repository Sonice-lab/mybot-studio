package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.global.external.ai.LlmClient;
import com.ragdesk.platform.knowledge.service.HybridRetriever.RetrievedChunk;
import com.ragdesk.platform.knowledge.service.HybridRetriever.SearchResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

// 질문 → 검색 → (근거 부족이면 FALLBACK) → LLM 답변 → 인용 검사 → 결과 (#44, 상세설계 8장)
// 쓰는 곳: #49 방문자 질문, #46 검수. 트랜잭션 없음: 검색·LLM은 외부 호출이라 DB 잠금 없이
@Slf4j
@Service
@RequiredArgsConstructor
public class RagAnswerService {

    public enum Outcome { ANSWERED, FALLBACK, ERROR }

    public static final String INSUFFICIENT_EVIDENCE = "INSUFFICIENT_EVIDENCE"; // 상세설계 7장 판정 코드와 같은 이름
    public static final String SEARCH_ERROR = "SEARCH_ERROR";
    public static final String LLM_ERROR = "LLM_ERROR";
    public static final String LLM_NOT_READY = "LLM_NOT_READY";

    private final HybridRetriever hybridRetriever;
    // shortcut: prod용 실제 LLM(#12)이 아직 없어 기동이 깨지지 않게 선택 주입(없으면 ERROR). #12 머지 후 LlmClient 직접 주입으로
    private final ObjectProvider<LlmClient> llmClient;

    // 인용 청크의 쪽 번호. 방문자 응답에서는 호출하는 쪽(#49)이 빼고 보냄 (출처는 운영자 검수용)
    public record Citation(Long chunkId, int pageStart, int pageEnd) {}

    // ANSWERED만 answer·citations가 있음. FALLBACK·ERROR는 reason만 → 문의처 안내 문구는 호출하는 쪽이 설정에서 만듦
    public record RagAnswer(Outcome outcome, String answer, List<Citation> citations, String reason) {
        static RagAnswer of(Outcome outcome, String reason) {
            return new RagAnswer(outcome, null, List.of(), reason);
        }
    }

    public RagAnswer answer(Long knowledgeVersionId, Long settingId, String question) {
        SearchResult search;
        try {
            search = hybridRetriever.search(knowledgeVersionId, settingId, question);
        } catch (RuntimeException e) {
            // 임베딩 장애 등 외부 오류 → ERROR. 버그도 여기로 올 수 있어 스택을 남김
            log.error("검색 실패 (version {})", knowledgeVersionId, e);
            return RagAnswer.of(Outcome.ERROR, SEARCH_ERROR);
        }
        if (!search.evidenceSufficient()) {
            return RagAnswer.of(Outcome.FALLBACK, INSUFFICIENT_EVIDENCE); // LLM을 부르지 않음 (비용·지어내기 방지)
        }

        LlmClient client = llmClient.getIfAvailable();
        if (client == null) {
            return RagAnswer.of(Outcome.ERROR, LLM_NOT_READY);
        }
        String raw;
        try {
            raw = client.complete(PromptBuilder.SYSTEM_PROMPT, PromptBuilder.userPrompt(search.chunks(), question));
        } catch (RuntimeException e) {
            // LlmClient 계약: 실패·시간 초과는 예외로 알림
            log.warn("LLM 호출 실패 (version {}): {}", knowledgeVersionId, e.toString());
            return RagAnswer.of(Outcome.ERROR, LLM_ERROR);
        }

        Set<Long> givenIds = search.chunks().stream().map(RetrievedChunk::chunkId).collect(Collectors.toSet());
        CitationValidator.Result checked = CitationValidator.validate(raw, givenIds);
        if (!checked.valid()) {
            return RagAnswer.of(Outcome.FALLBACK, checked.reason()); // 믿을 수 없는 답은 보내지 않음 (AC-17)
        }
        List<Citation> citations = search.chunks().stream()
            .filter(c -> checked.citedChunkIds().contains(c.chunkId()))
            .map(c -> new Citation(c.chunkId(), c.pageStart(), c.pageEnd()))
            .toList();
        return new RagAnswer(Outcome.ANSWERED, checked.answer(), citations, null);
    }
}
