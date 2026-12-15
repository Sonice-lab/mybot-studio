package com.ragdesk.platform.knowledge.service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

// LLM 답을 믿기 전에 검사 (#44, 상세설계 8장: 구조·인용 ID 허용 목록·빈 답변). AC-17
// 인용 검사로는 "답이 자료와 맞는지"까지는 보장 못 함 (그 검증은 #47 평가 후, RAG-D01)
public final class CitationValidator {

    public static final String INVALID_OUTPUT = "INVALID_OUTPUT";       // JSON 모양이 아님
    public static final String EMPTY_ANSWER = "EMPTY_ANSWER";           // 답이 비었음 (LLM이 "모른다"고 한 경우 포함)
    public static final String NO_CITATION = "NO_CITATION";             // 근거를 하나도 안 밝힘
    public static final String INVALID_CITATION = "INVALID_CITATION";   // 주지 않은 청크 id를 인용

    private static final JsonMapper JSON = new JsonMapper();

    private CitationValidator() {}

    // valid면 answer·citedChunkIds가 채워지고, 아니면 reason에 실패 이유
    public record Result(boolean valid, String answer, List<Long> citedChunkIds, String reason) {
        static Result fail(String reason) {
            return new Result(false, null, List.of(), reason);
        }
    }

    public static Result validate(String raw, Set<Long> givenChunkIds) {
        JsonNode root;
        try {
            root = JSON.readTree(stripCodeFence(raw));
        } catch (JacksonException e) {
            return Result.fail(INVALID_OUTPUT);
        }
        JsonNode answer = root.get("answer");
        JsonNode cited = root.get("citedChunkIds");
        if (answer == null || !answer.isString() || cited == null || !cited.isArray()) {
            return Result.fail(INVALID_OUTPUT);
        }
        if (answer.asString().isBlank()) {
            return Result.fail(EMPTY_ANSWER);
        }
        List<Long> ids = new ArrayList<>();
        for (JsonNode id : cited) {
            if (!id.isIntegralNumber()) {
                return Result.fail(INVALID_OUTPUT);
            }
            ids.add(id.asLong());
        }
        if (ids.isEmpty()) {
            return Result.fail(NO_CITATION);
        }
        // 준 적 없는 id = 자료에 없는 근거를 지어냈거나 다른 고객 청크를 말함 → 믿지 않음
        if (!givenChunkIds.containsAll(ids)) {
            return Result.fail(INVALID_CITATION);
        }
        return new Result(true, answer.asString().strip(), List.copyOf(ids), null);
    }

    // LLM이 ```json ... ``` 으로 감싸 보내는 경우가 흔해서 벗겨 냄
    private static String stripCodeFence(String raw) {
        String s = raw == null ? "" : raw.strip();
        if (s.startsWith("```")) {
            s = s.replaceFirst("^```[a-zA-Z]*\\s*", "").replaceFirst("\\s*```$", "");
        }
        return s;
    }
}
