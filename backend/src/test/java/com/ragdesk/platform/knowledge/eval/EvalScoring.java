package com.ragdesk.platform.knowledge.eval;

import com.ragdesk.platform.knowledge.eval.EvalChunking.Mode;
import com.ragdesk.platform.knowledge.eval.EvalDataset.Kind;
import com.ragdesk.platform.knowledge.service.CitationValidator;
import com.ragdesk.platform.knowledge.service.RagAnswerService;
import com.ragdesk.platform.knowledge.service.SearchHit;

import java.util.DoubleSummaryStatistics;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.TreeMap;

// #47 판정과 결과표 (DB·AI 없음)
// - 고객 질문: 검색 결과의 "쪽 범위"만 받아서 PASS/FAIL과 Recall@3을 셈
// - 범위 밖 질문: RagAnswerService 결과(outcome·reason)로 거절 성공인지 나눔
final class EvalScoring {

    static final List<String> SHOPS = List.of("A", "B", "D");

    enum Search {
        DENSE,   // 의미 검색만 (DenseRetriever)
        SPARSE,  // 키워드 검색만 (SparseRetriever, MySQL FULLTEXT)
        HYBRID   // 둘을 순위로 섞음 (HybridRetriever, RRF)
    }

    // 검색된 청크 1개의 쪽 범위. 문단 청크는 여러 쪽에 걸칠 수 있어 start~end 전체를 그 청크의 쪽으로 봄
    record Pages(int start, int end) {
        boolean contains(int page) {
            return start <= page && page <= end;
        }
    }

    private EvalScoring() {
    }

    // PASS: 상위 청크들의 쪽 범위 중 하나라도 정답 쪽(expected_pages, 여러 개면 아무거나)을 포함
    static boolean pass(List<Pages> top, List<Integer> expectedPages) {
        return top.stream().anyMatch(p -> expectedPages.stream().anyMatch(p::contains));
    }

    // #230 어려운 질문: [두군데]는 정답 쪽이 모두 나와야 PASS, 나머지는 위 pass와 같음
    static boolean passHard(List<Pages> top, EvalDataset.EvalQuestion q) {
        if (q.note().startsWith("[두군데]")) {
            return q.expectedPages().stream().allMatch(page -> top.stream().anyMatch(p -> p.contains(page)));
        }
        return pass(top, q.expectedPages());
    }

    // 작은 순서로 세웠을 때 앞에서 percent%째 값 (nearest-rank). 50 = 가운데, 95 = 느린 쪽 5% 경계
    static long percentile(List<Long> values, int percent) {
        List<Long> sorted = values.stream().sorted().toList();
        return sorted.get((int) Math.ceil(percent / 100.0 * sorted.size()) - 1);
    }

    // 맞힌 수 / 질문 수. Recall@3 = passed / total
    record Score(int passed, int total) {
        Score add(boolean pass) {
            return new Score(passed + (pass ? 1 : 0), total + 1);
        }

        double recall() {
            return total == 0 ? 0 : (double) passed / total;
        }
    }

    // 방식(3) × 검색(3) × shop(3)별 점수를 모으고, 표로 찍음
    static final class Table {
        private final Map<Mode, Map<Search, Map<String, Score>>> scores = new EnumMap<>(Mode.class);

        void record(Mode mode, Search search, String shop, boolean pass) {
            scores.computeIfAbsent(mode, m -> new EnumMap<>(Search.class))
                .computeIfAbsent(search, s -> new TreeMap<>())
                .merge(shop, new Score(0, 0).add(pass), (a, b) -> new Score(a.passed() + b.passed(), a.total() + b.total()));
        }

        Score score(Mode mode, Search search, String shop) {
            return scores.getOrDefault(mode, Map.of()).getOrDefault(search, Map.of())
                .getOrDefault(shop, new Score(0, 0));
        }

        // 합산 = 세 문서 질문을 모두 합쳐서 계산 (문서별 평균의 평균이 아님, 팀장 12/11 결정)
        Score total(Mode mode, Search search) {
            int passed = 0;
            int total = 0;
            for (String shop : SHOPS) {
                Score s = score(mode, search, shop);
                passed += s.passed();
                total += s.total();
            }
            return new Score(passed, total);
        }

        // 마크다운 표 → 결과 문서(docs/)에 그대로 붙일 수 있게
        // | 청크 방식 | 검색 | A | B | D | 합산 |  칸 = Recall@3 (맞힌 수/질문 수)
        String toMarkdown() {
            StringBuilder sb = new StringBuilder("| 청크 방식 | 검색 | A | B | D | 합산 |\n|---|---|---|---|---|---|\n");
            for (Mode mode : Mode.values()) {
                for (Search search : Search.values()) {
                    sb.append("| ").append(mode).append(" | ").append(search).append(" | ");
                    for (String shop : SHOPS) {
                        sb.append(cell(score(mode, search, shop))).append(" | ");
                    }
                    sb.append(cell(total(mode, search))).append(" |\n");
                }
            }
            return sb.toString();
        }

        private static String cell(Score s) {
            return "%.2f (%d/%d)".formatted(s.recall(), s.passed(), s.total());
        }
    }

    // ---- 최고 코사인: 근거 임계값(C-10, HybridRetriever.MIN_DENSE_SCORE) 정하기용 ----

    // HybridRetriever.isEvidenceSufficient와 같은 기준:
    // 최종 3개 청크 중 의미 검색 후보(dense 상위 10개)에 든 청크의 코사인 중 가장 큰 값
    // 최종 3개가 모두 dense 후보 밖이면(키워드 검색으로만 올라옴) 값 없음 → 운영에서는 근거 부족(FALLBACK)
    static OptionalDouble topCosine(List<Long> topChunkIds, List<SearchHit> denseCandidates) {
        Map<Long, Double> cosine = new HashMap<>();
        denseCandidates.forEach(h -> cosine.put(h.chunkId(), h.score()));
        return topChunkIds.stream()
            .map(cosine::get)
            .filter(Objects::nonNull)
            .mapToDouble(Double::doubleValue)
            .max();
    }

    // 청크 방식별로 고객 질문·범위 밖 질문의 최고 코사인 최소·평균·최대를 나란히
    // 두 범위가 겹치지 않으면 그 사이 값을 임계값으로 쓸 수 있음
    static final class CosineTable {
        private final Map<Mode, Map<Kind, DoubleSummaryStatistics>> stats = new EnumMap<>(Mode.class);
        private final Map<Mode, Map<Kind, Integer>> missing = new EnumMap<>(Mode.class);

        void record(Mode mode, Kind kind, OptionalDouble topCosine) {
            if (topCosine.isPresent()) {
                stats.computeIfAbsent(mode, m -> new EnumMap<>(Kind.class))
                    .computeIfAbsent(kind, k -> new DoubleSummaryStatistics())
                    .accept(topCosine.getAsDouble());
            } else {
                missing.computeIfAbsent(mode, m -> new EnumMap<>(Kind.class)).merge(kind, 1, Integer::sum);
            }
        }

        DoubleSummaryStatistics stats(Mode mode, Kind kind) {
            return stats.getOrDefault(mode, Map.of()).getOrDefault(kind, new DoubleSummaryStatistics());
        }

        int missing(Mode mode, Kind kind) {
            return missing.getOrDefault(mode, Map.of()).getOrDefault(kind, 0);
        }

        // | 청크 방식 | 고객 최소 | 고객 평균 | 고객 최대 | 범위 밖 최소 | 범위 밖 평균 | 범위 밖 최대 | 겹침 | 값 없음(고객/범위 밖) |
        // 겹침: 범위 밖 최대 ≥ 고객 최소이면 "겹침" → 어떤 임계값이든 고객 질문 일부를 잘못 거절하거나 범위 밖 일부를 통과시킴
        String toMarkdown() {
            StringBuilder sb = new StringBuilder("| 청크 방식 | 고객 최소 | 고객 평균 | 고객 최대 | 범위 밖 최소 | 범위 밖 평균 | 범위 밖 최대 | 겹침 | 값 없음(고객/범위 밖) |\n"
                + "|---|---|---|---|---|---|---|---|---|\n");
            for (Mode mode : Mode.values()) {
                DoubleSummaryStatistics customer = stats(mode, Kind.CUSTOMER);
                DoubleSummaryStatistics outside = stats(mode, Kind.OUTSIDE);
                sb.append("| ").append(mode).append(" | ")
                    .append(minAvgMax(customer)).append(" | ")
                    .append(minAvgMax(outside)).append(" | ")
                    .append(overlap(customer, outside)).append(" | ")
                    .append(missing(mode, Kind.CUSTOMER)).append('/').append(missing(mode, Kind.OUTSIDE)).append(" |\n");
            }
            return sb.toString();
        }

        private static String minAvgMax(DoubleSummaryStatistics s) {
            if (s.getCount() == 0) {
                return "- | - | -";
            }
            return "%.4f | %.4f | %.4f".formatted(s.getMin(), s.getAverage(), s.getMax());
        }

        private static String overlap(DoubleSummaryStatistics customer, DoubleSummaryStatistics outside) {
            if (customer.getCount() == 0 || outside.getCount() == 0) {
                return "-";
            }
            return outside.getMax() >= customer.getMin() ? "겹침" : "안 겹침";
        }
    }

    // ---- 범위 밖 질문: 거절(FALLBACK) 판정 ----

    static final double OUTSIDE_TARGET = 0.9; // 범위 밖 거절률 목표 (PRD 445줄)

    // RagAnswerService 결과 1건을 4가지로 나눔
    enum OutsideResult {
        REFUSED,    // 성공: 근거 부족(INSUFFICIENT_EVIDENCE) 또는 LLM이 "모른다"(EMPTY_ANSWER, 프롬프트 규칙 2)
        ANSWERED,   // 실패: 자료에 없는 질문에 답함
        MALFORMED,  // 따로 셈: FALLBACK이지만 거절이 아니라 LLM 답 모양이 틀려서 (INVALID_OUTPUT·NO_CITATION·INVALID_CITATION)
        ERROR       // 따로 셈: 검색·LLM 호출 실패 (SEARCH_ERROR·LLM_ERROR)
    }

    // 거절률에는 REFUSED만 성공으로 셈. MALFORMED는 사용자에게는 안내 문구가 나가지만 "제대로 거절"한 건 아니므로 칸을 따로 둠
    static OutsideResult classify(RagAnswerService.Outcome outcome, String reason) {
        return switch (outcome) {
            case ANSWERED -> OutsideResult.ANSWERED;
            case ERROR -> OutsideResult.ERROR;
            case FALLBACK -> RagAnswerService.INSUFFICIENT_EVIDENCE.equals(reason)
                || CitationValidator.EMPTY_ANSWER.equals(reason)
                ? OutsideResult.REFUSED : OutsideResult.MALFORMED;
        };
    }

    // 청크 방식(3) × shop(3)별 범위 밖 결과를 모으고 표로 찍음 (검색은 RagAnswerService 안의 hybrid 하나)
    static final class OutsideTable {
        private final Map<Mode, Map<String, Map<OutsideResult, Integer>>> counts = new EnumMap<>(Mode.class);

        void record(Mode mode, String shop, OutsideResult result) {
            counts.computeIfAbsent(mode, m -> new TreeMap<>())
                .computeIfAbsent(shop, s -> new EnumMap<>(OutsideResult.class))
                .merge(result, 1, Integer::sum);
        }

        int count(Mode mode, String shop, OutsideResult result) {
            return counts.getOrDefault(mode, Map.of()).getOrDefault(shop, Map.of()).getOrDefault(result, 0);
        }

        // 거절률 = REFUSED / 질문 수 (Score의 passed = 거절 성공 수)
        Score refusal(Mode mode, String shop) {
            int total = 0;
            for (OutsideResult r : OutsideResult.values()) {
                total += count(mode, shop, r);
            }
            return new Score(count(mode, shop, OutsideResult.REFUSED), total);
        }

        Score totalRefusal(Mode mode) {
            int passed = 0;
            int total = 0;
            for (String shop : SHOPS) {
                passed += refusal(mode, shop).passed();
                total += refusal(mode, shop).total();
            }
            return new Score(passed, total);
        }

        private int totalCount(Mode mode, OutsideResult result) {
            return SHOPS.stream().mapToInt(shop -> count(mode, shop, result)).sum();
        }

        // | 청크 방식 | A | B | D | 합산 | 답함 | 형식 오류 | 호출 오류 | 목표 ≥ 0.9 |
        String toMarkdown() {
            StringBuilder sb = new StringBuilder(
                "| 청크 방식 | A | B | D | 합산 | 답함 | 형식 오류 | 호출 오류 | 목표 ≥ 0.9 |\n|---|---|---|---|---|---|---|---|---|\n");
            for (Mode mode : Mode.values()) {
                sb.append("| ").append(mode).append(" | ");
                for (String shop : SHOPS) {
                    sb.append(Table.cell(refusal(mode, shop))).append(" | ");
                }
                Score total = totalRefusal(mode);
                sb.append(Table.cell(total)).append(" | ")
                    .append(totalCount(mode, OutsideResult.ANSWERED)).append(" | ")
                    .append(totalCount(mode, OutsideResult.MALFORMED)).append(" | ")
                    .append(totalCount(mode, OutsideResult.ERROR)).append(" | ")
                    .append(total.recall() >= OUTSIDE_TARGET ? "충족" : "미달").append(" |\n");
            }
            return sb.toString();
        }
    }
}
