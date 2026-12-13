package com.ragdesk.platform.knowledge.eval;

import com.ragdesk.platform.knowledge.eval.EvalChunking.Mode;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

// #47 판정과 결과표 (DB·AI 없음). 검색 결과의 "쪽 범위"만 받아서 PASS/FAIL과 Recall@3을 셈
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
}
