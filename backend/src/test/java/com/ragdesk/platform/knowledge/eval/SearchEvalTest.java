package com.ragdesk.platform.knowledge.eval;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.external.ai.ClaudeLlmClient;
import com.ragdesk.platform.global.external.ai.EmbeddingClient;
import com.ragdesk.platform.global.external.ai.FakeEmbeddingClient;
import com.ragdesk.platform.global.external.ai.FakeLlmClient;
import com.ragdesk.platform.global.external.ai.LlmClient;
import com.ragdesk.platform.global.external.ai.VoyageEmbeddingClient;
import com.ragdesk.platform.knowledge.chunk.ChunkDraft;
import com.ragdesk.platform.knowledge.chunk.ChunkProperties;
import com.ragdesk.platform.knowledge.chunk.Chunker;
import com.ragdesk.platform.knowledge.entity.Chunk;
import com.ragdesk.platform.knowledge.eval.EvalChunking.Mode;
import com.ragdesk.platform.knowledge.eval.EvalDataset.EvalQuestion;
import com.ragdesk.platform.knowledge.eval.EvalDataset.Kind;
import com.ragdesk.platform.knowledge.eval.EvalScoring.CosineTable;
import com.ragdesk.platform.knowledge.eval.EvalScoring.OutsideTable;
import com.ragdesk.platform.knowledge.eval.EvalScoring.Pages;
import com.ragdesk.platform.knowledge.eval.EvalScoring.Search;
import com.ragdesk.platform.knowledge.eval.EvalScoring.Table;
import com.ragdesk.platform.knowledge.service.ChunkEmbeddingService;
import com.ragdesk.platform.knowledge.service.DenseRetriever;
import com.ragdesk.platform.knowledge.service.HybridRetriever;
import com.ragdesk.platform.knowledge.service.HybridRetriever.RetrievedChunk;
import com.ragdesk.platform.knowledge.service.HybridRetriever.SearchResult;
import com.ragdesk.platform.knowledge.service.RagAnswerService;
import com.ragdesk.platform.knowledge.service.RagAnswerService.RagAnswer;
import com.ragdesk.platform.knowledge.service.SearchHit;
import com.ragdesk.platform.knowledge.service.SparseRetriever;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

// #47 검색 품질 평가: 저장 → 검색 3가지 → 판정 → 결과표 (고객 질문 60개) + 범위 밖 질문 6개 거절률 + 최고 코사인
// 기본은 test 프로필의 Fake 임베딩·Fake LLM (숫자에 뜻이 없음 → 흐름과 표 모양만 확인)
// @Transactional 롤백을 쓰지 않음: FULLTEXT는 커밋된 행만 검색 → 실제로 저장하고 끝나면 직접 지움 (HybridRetrieverTest와 같음)
//
// 실행 방법 (평소 test·CI에서는 건너뜀, Docker 필요). 결과는 build/test-results/test/TEST-*SearchEvalTest.xml의 system-out
// (--rerun: 환경 변수만 바꾸면 Gradle이 "바뀐 것 없음"으로 보고 테스트를 다시 안 돌릴 수 있어서)
// 1) Fake로 (약 1분):
//   cd backend
//   $env:RUN_SEARCH_EVAL='true'; .\gradlew.bat test --tests '*SearchEvalTest*' --rerun
// 2) 진짜 Voyage·Claude로 (비용 발생). 별도 PowerShell 창에서, .env의 ANTHROPIC_API_KEY 줄만 그 창에 설정(전역 등록 금지)
//    VOYAGE_API_KEY는 전역 환경 변수를 씀. --no-daemon: Gradle 데몬에 키가 남지 않게
//   cd backend   # 저장소(mybot-studio) 루트에서
//   $l = (Select-String -Path ..\infra\.env -Pattern '^ANTHROPIC_API_KEY=').Line; $env:ANTHROPIC_API_KEY = $l.Substring(18).Trim().Trim('"')
//   $env:TEMP='C:\Temp'; $env:TMP='C:\Temp'; $env:RUN_SEARCH_EVAL='true'; $env:RUN_SEARCH_EVAL_REAL='true'
//   .\gradlew.bat test --tests '*SearchEvalTest*' --rerun --no-daemon
//   Remove-Item Env:ANTHROPIC_API_KEY, Env:RUN_SEARCH_EVAL_REAL
// 키 여부(VOYAGE_API_KEY)로 켜지 않음: 이 PC처럼 키가 전역에 있으면 평소 test에서도 돌아 버리므로 명시적 스위치만
@EnabledIfEnvironmentVariable(named = "RUN_SEARCH_EVAL", matches = "true")
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class SearchEvalTest {

    // 평가에서 쓰는 AI 클라이언트 (이 테스트 클래스에만 적용)
    // - 평소(RUN_SEARCH_EVAL_REAL 꺼짐): test 프로필의 Fake를 그대로 씀
    // - 진짜 측정(RUN_SEARCH_EVAL_REAL=true): 진짜 Voyage 임베딩·Claude. 운영 구현은 prod 프로필에만 있는데
    //   prod를 켜면 DB·S3 설정까지 바뀌므로 이 두 개만 직접 만들어 끼움
    // 두 경우 모두 호출 수를 세는 껍데기로 감싸 @Primary로 등록 → 질문 임베딩 캐시가 평소 Fake에서도 검증됨
    @TestConfiguration
    static class EvalAiConfig {

        @Bean
        @Primary
        CountingEmbeddingClient evalEmbeddingClient(FakeEmbeddingClient fake,
                                                    @Value("${RUN_SEARCH_EVAL_REAL:false}") boolean real,
                                                    @Value("${VOYAGE_API_KEY:}") String key) {
            return new CountingEmbeddingClient(real ? new VoyageEmbeddingClient(requireKey("VOYAGE_API_KEY", key)) : fake);
        }

        @Bean
        @Primary
        CountingLlmClient evalLlmClient(FakeLlmClient fake,
                                        @Value("${RUN_SEARCH_EVAL_REAL:false}") boolean real,
                                        @Value("${ANTHROPIC_API_KEY:}") String key) {
            return new CountingLlmClient(real ? new ClaudeLlmClient(requireKey("ANTHROPIC_API_KEY", key)) : fake);
        }

        // 진짜 측정인데 키가 없으면 시작부터 실패 (조용히 Fake로 돌거나, 호출마다 오류로 표가 채워지지 않게)
        private static String requireKey(String name, String key) {
            if (key == null || key.isBlank()) {
                throw new IllegalStateException("RUN_SEARCH_EVAL_REAL=true인데 " + name + " 환경 변수가 없습니다");
            }
            return key;
        }
    }

    // 임베딩 껍데기: 같은 질문 문자열은 한 번만 임베딩(질문 임베딩만 기억), 실제로 나간 호출 수를 셈
    // 청크 임베딩(embedDocuments)은 버전마다 내용이 달라 기억하지 않고 그대로 넘김
    static final class CountingEmbeddingClient implements EmbeddingClient {
        private final EmbeddingClient delegate;
        private final Map<String, float[]> queryCache = new ConcurrentHashMap<>();
        final AtomicInteger documentCalls = new AtomicInteger();
        final AtomicInteger queryCalls = new AtomicInteger();

        CountingEmbeddingClient(EmbeddingClient delegate) {
            this.delegate = delegate;
        }

        @Override
        public List<float[]> embedDocuments(List<String> texts) {
            documentCalls.incrementAndGet();
            return delegate.embedDocuments(texts);
        }

        @Override
        public float[] embedQuery(String text) {
            // 같은 배열을 여러 번 돌려줌: DenseRetriever는 읽기만 함
            return queryCache.computeIfAbsent(text, t -> {
                queryCalls.incrementAndGet();
                return delegate.embedQuery(t);
            });
        }

        @Override
        public String modelId() {
            return delegate.modelId();
        }

        @Override
        public int dimension() {
            return delegate.dimension();
        }
    }

    // LLM 껍데기: 호출 수만 셈 (답은 매번 새로 받음)
    static final class CountingLlmClient implements LlmClient {
        private final LlmClient delegate;
        final AtomicInteger calls = new AtomicInteger();

        CountingLlmClient(LlmClient delegate) {
            this.delegate = delegate;
        }

        @Override
        public String complete(String systemPrompt, String userPrompt) {
            calls.incrementAndGet();
            return delegate.complete(systemPrompt, userPrompt);
        }

        // 결과 줄에 어떤 LLM으로 쟀는지 적으려고 (FakeLlmClient / ClaudeLlmClient)
        String name() {
            return delegate.getClass().getSimpleName();
        }
    }

    @Autowired CountingEmbeddingClient countingEmbeddingClient; // 호출 수 출력용 (EmbeddingClient로 주입되는 것과 같은 빈)
    @Autowired CountingLlmClient countingLlmClient;

    @Autowired Chunker chunker;
    @Autowired ChunkProperties chunkProperties;   // application.yml의 rag.chunk (운영과 같은 값)
    @Autowired EmbeddingClient embeddingClient;
    @Autowired ChunkEmbeddingService chunkEmbeddingService;
    @Autowired DenseRetriever denseRetriever;
    @Autowired SparseRetriever sparseRetriever;
    @Autowired HybridRetriever hybridRetriever;
    @Autowired RagAnswerService ragAnswerService; // 범위 밖 질문용 (실제 답변 흐름)
    @Autowired JdbcTemplate jdbc;

    // 지울 때 쓰려고 만든 행 id를 기억
    private Long memberId;
    private Long workspaceId;
    private Long botId;
    private Long roomId;
    private Long jobId;
    private Long submissionId;
    private final List<Long> versionIds = new ArrayList<>();

    @Test
    @DisabledIfEnvironmentVariable(named = "RUN_SEARCH_EVAL_HARD", matches = "true")
    void 고객_질문_Recall과_범위_밖_거절률을_채점해_결과표를_만든다() {
        insertCustomer();

        // 1) 방식 × shop마다 지식 버전 1개 (9개). 그 shop 질문은 그 버전에서만 검색 → 다른 문서 청크가 섞이지 않음
        Map<Mode, Map<String, Long>> versionOf = new HashMap<>();
        Map<Long, Pages> pagesOf = new HashMap<>(); // 청크 id → 쪽 범위 (dense·sparse 결과는 id만 주므로)
        for (Mode mode : Mode.values()) {
            for (String shop : EvalScoring.SHOPS) {
                Long versionId = insertVersion();
                List<ChunkDraft> drafts = EvalChunking.chunks(mode, EvalDataset.pages(shop), chunker, chunkProperties);
                for (Chunk chunk : chunkEmbeddingService.embedAndSave(versionId, drafts)) { // 운영과 같은 저장 코드
                    pagesOf.put(chunk.getId(), new Pages(chunk.getPageStart(), chunk.getPageEnd()));
                }
                versionOf.computeIfAbsent(mode, m -> new HashMap<>()).put(shop, versionId);
            }
        }

        // 2) 고객 질문마다 9조합 검색 → 상위 3개 쪽 범위로 판정
        List<EvalQuestion> questions = EvalDataset.questions().stream()
            .filter(q -> q.kind() == Kind.CUSTOMER) // 범위 밖 질문(거절 판정)은 4단계
            .toList();
        Table table = new Table();
        CosineTable cosineTable = new CosineTable(); // 최고 코사인 (C-10 임계값용, hybrid 결과 기준)
        for (EvalQuestion q : questions) {
            for (Mode mode : Mode.values()) {
                Long versionId = versionOf.get(mode).get(q.shop());
                // settingId는 아직 쓰지 않는 값(HybridRetriever shortcut) → null. 최종 3개(TOP_K)를 그대로 받음
                SearchResult hybrid = hybridRetriever.search(versionId, null, q.question());
                recordTopCosine(cosineTable, mode, q, versionId, hybrid);
                for (Search search : Search.values()) {
                    List<Pages> top = top3(search, versionId, q.question(), pagesOf, hybrid);
                    table.record(mode, search, q.shop(), EvalScoring.pass(top, q.expectedPages()));
                }
            }
        }

        // 3) 범위 밖 질문 6개: 실제 답변 흐름(RagAnswerService = hybrid 검색 → 근거 판단 → LLM → 인용 검사)으로 물어
        //    FALLBACK(제대로 거절)이면 성공. 청크 방식 3가지 버전에서 각각 물음
        List<EvalQuestion> outside = EvalDataset.questions().stream()
            .filter(q -> q.kind() == Kind.OUTSIDE)
            .toList();
        OutsideTable outsideTable = new OutsideTable();
        for (EvalQuestion q : outside) {
            for (Mode mode : Mode.values()) {
                Long versionId = versionOf.get(mode).get(q.shop());
                // settingId는 아직 쓰지 않는 값 → null (HybridRetriever shortcut)
                RagAnswer answer = ragAnswerService.answer(versionId, null, q.question());
                outsideTable.record(mode, q.shop(), EvalScoring.classify(answer.outcome(), answer.reason()));
                // RagAnswerService는 점수를 밖으로 주지 않음 → 같은 검색을 한 번 더 해서 최고 코사인을 구함
                recordTopCosine(cosineTable, mode, q, versionId, hybridRetriever.search(versionId, null, q.question()));
            }
        }
        // 4) 결과 출력: 실제로 나간 외부 호출 수 → 표 3개 (질문별 코사인은 위 [eval-cosine] 줄)
        System.out.println("[eval-search] 호출 수 (임베딩 " + embeddingClient.modelId() + ", LLM " + countingLlmClient.name()
            + "): 청크 임베딩 " + countingEmbeddingClient.documentCalls.get()
            + "번, 질의 임베딩 " + countingEmbeddingClient.queryCalls.get()
            + "번, LLM " + countingLlmClient.calls.get() + "번");
        System.out.println("[eval-search] Recall@3\n" + table.toMarkdown());
        System.out.println("[eval-search] 범위 밖 거절률\n" + outsideTable.toMarkdown());
        System.out.println("[eval-search] 최고 코사인 (hybrid 최종 3개 기준)\n" + cosineTable.toMarkdown());
        assertThat(outside).hasSize(6);
        for (Mode mode : Mode.values()) {
            assertThat(outsideTable.totalRefusal(mode).total()).isEqualTo(6); // 방식마다 6문항 모두 채점
        }
        // 질문 임베딩 캐시: 서로 다른 질문 문장 수만큼만 실제로 임베딩 (방식·검색을 바꿔도 다시 부르지 않음)
        long distinctQuestions = EvalDataset.questions().stream().map(EvalQuestion::question).distinct().count();
        assertThat(countingEmbeddingClient.queryCalls.get()).isEqualTo((int) distinctQuestions);
        assertThat(countingEmbeddingClient.documentCalls.get()).isEqualTo(9); // 버전마다 1번

        // Fake라 숫자는 확인하지 않음 → 9조합 모두 60문항(A·B·D 각 20)을 채점했는지만
        assertThat(questions).hasSize(60);
        for (Mode mode : Mode.values()) {
            for (Search search : Search.values()) {
                assertThat(table.total(mode, search).total()).isEqualTo(60);
                for (String shop : EvalScoring.SHOPS) {
                    assertThat(table.score(mode, search, shop).total()).isEqualTo(20);
                }
            }
        }
    }

    // #230 어려운 질문 30개를 운영 그대로(Chunker + HybridRetriever) 채점하고 검색 시간을 잼
    // 위 실행 방법에 $env:RUN_SEARCH_EVAL_HARD='true'를 더하면 60문항 대신 이것만 돎
    @Test
    @EnabledIfEnvironmentVariable(named = "RUN_SEARCH_EVAL_HARD", matches = "true")
    void 어려운_질문을_채점하고_검색_시간을_잰다() {
        insertCustomer();
        Map<String, Long> versionOf = new HashMap<>();
        for (String shop : EvalScoring.SHOPS) {
            Long versionId = insertVersion();
            chunkEmbeddingService.embedAndSave(versionId, chunker.split(EvalDataset.pages(shop), chunkProperties));
            versionOf.put(shop, versionId);
        }
        // 첫 검색에만 붙는 준비 시간(벡터 읽기, 연결)이 1번 질문의 기록에 섞이지 않게
        versionOf.values().forEach(id -> hybridRetriever.search(id, null, "워밍업"));

        List<EvalQuestion> questions = EvalDataset.hardQuestions();
        Map<String, int[]> byTag = new LinkedHashMap<>(); // 종류 → {정답 수, 1등 정답 수, 질문 수}
        Map<EvalScoring.OutsideResult, Integer> outside = new EnumMap<>(EvalScoring.OutsideResult.class);
        List<Long> embedMs = new ArrayList<>();
        List<Long> searchMs = new ArrayList<>();
        List<Long> totalMs = new ArrayList<>();
        int answerable = 0; // 정답 쪽을 찾았고 근거 임계값도 넘은 수
        for (EvalQuestion q : questions) {
            Long versionId = versionOf.get(q.shop());
            long t0 = System.nanoTime();
            embeddingClient.embedQuery(q.question().strip()); // 처음 보는 질문 → 실제 호출, 결과는 캐시에 남음
            long t1 = System.nanoTime();
            SearchResult result = hybridRetriever.search(versionId, null, q.question()); // 위 캐시를 씀 → 임베딩 뺀 시간
            long t2 = System.nanoTime();
            embedMs.add((t1 - t0) / 1_000_000);
            searchMs.add((t2 - t1) / 1_000_000);
            totalMs.add((t2 - t0) / 1_000_000);

            List<Pages> top = result.chunks().stream().map(c -> new Pages(c.pageStart(), c.pageEnd())).toList();
            String tag = q.note().substring(0, q.note().indexOf(']') + 1);
            String verdict;
            if (q.kind() == Kind.OUTSIDE) {
                RagAnswer answer = ragAnswerService.answer(versionId, null, q.question());
                EvalScoring.OutsideResult r = EvalScoring.classify(answer.outcome(), answer.reason());
                outside.merge(r, 1, Integer::sum);
                verdict = r + (answer.reason() == null ? "" : " (" + answer.reason() + ")");
            } else {
                boolean pass = EvalScoring.passHard(top, q);
                int[] count = byTag.computeIfAbsent(tag, t -> new int[3]);
                count[0] += pass ? 1 : 0;
                count[1] += EvalScoring.passHard(top.subList(0, Math.min(1, top.size())), q) ? 1 : 0;
                count[2]++;
                answerable += pass && result.evidenceSufficient() ? 1 : 0;
                verdict = (pass ? "PASS" : "FAIL") + (result.evidenceSufficient() ? "" : " (임계값 미만)");
                // 임계값을 0.35 → 0.25로 내려 살아나는 두 질문만 답변까지 받아 봄 (전체를 물으면 LLM 호출만 늘어남)
                if (List.of("D-H02", "D-H03").contains(q.id())) {
                    RagAnswer answer = ragAnswerService.answer(versionId, null, q.question());
                    System.out.println("[eval-hard-answer] " + q.id() + " " + q.question() + " → " + answer.outcome() + " | "
                        + (answer.answer() == null ? answer.reason() : answer.answer().replaceAll("\\s+", " ")));
                }
            }
            System.out.println("[eval-hard] " + q.id() + " " + tag + " " + verdict + " | 정답 " + q.expectedPages()
                + " | 상위3 " + top.stream().map(p -> p.start() + "~" + p.end()).toList()
                + " | " + totalMs.getLast() + "ms | " + q.question());
        }

        StringBuilder sb = new StringBuilder("[eval-hard] 호출 수 (임베딩 " + embeddingClient.modelId() + ", LLM " + countingLlmClient.name()
            + "): 청크 임베딩 " + countingEmbeddingClient.documentCalls.get()
            + "번, 질의 임베딩 " + countingEmbeddingClient.queryCalls.get()
            + "번, LLM " + countingLlmClient.calls.get() + "번\n");
        sb.append("| 종류 | 상위 3개 안에 정답 | 1등이 정답 |\n|---|---|---|\n");
        byTag.forEach((tag, c) -> sb.append("| %s | %d/%d | %s |%n".formatted(tag, c[0], c[2],
            tag.equals("[두군데]") ? "-" : c[1] + "/" + c[2])));
        sb.append("| [없음] | 거절 %d, 답함 %d, 형식 오류 %d, 호출 오류 %d | - |%n".formatted(
            outside.getOrDefault(EvalScoring.OutsideResult.REFUSED, 0), outside.getOrDefault(EvalScoring.OutsideResult.ANSWERED, 0),
            outside.getOrDefault(EvalScoring.OutsideResult.MALFORMED, 0), outside.getOrDefault(EvalScoring.OutsideResult.ERROR, 0)));
        sb.append("| 검색 + 임계값 통과 | %d/24 | - |%n".formatted(answerable));
        sb.append("\n| 구간 | P50 (ms) | P95 (ms) |\n|---|---|---|\n");
        sb.append(timeRow("질문 임베딩 (Voyage)", embedMs)).append(timeRow("검색 (DB + 순위 섞기)", searchMs)).append(timeRow("합계", totalMs));
        System.out.println(sb);

        // 점수는 확인하지 않음(재는 게 목적) → 30문항이 빠짐없이 채점됐는지만
        assertThat(byTag.values().stream().mapToInt(c -> c[2]).sum()).isEqualTo(24);
        assertThat(outside.values().stream().mapToInt(Integer::intValue).sum()).isEqualTo(6);
    }

    private static String timeRow(String name, List<Long> ms) {
        return "| %s | %d | %d |%n".formatted(name, EvalScoring.percentile(ms, 50), EvalScoring.percentile(ms, 95));
    }

    // 검색 1번 → 상위 3개 청크의 쪽 범위 (hybrid는 이미 한 검색 결과를 그대로 씀)
    private List<Pages> top3(Search search, Long versionId, String question, Map<Long, Pages> pagesOf,
                             SearchResult hybrid) {
        return switch (search) {
            case DENSE -> pagesOfHits(denseRetriever.search(versionId, question, 3), pagesOf);
            case SPARSE -> pagesOfHits(sparseRetriever.search(versionId, question, 3), pagesOf);
            case HYBRID -> hybrid.chunks().stream()
                .map(c -> new Pages(c.pageStart(), c.pageEnd()))
                .toList();
        };
    }

    // 근거 판단(HybridRetriever.isEvidenceSufficient)과 같은 값: 최종 3개 중 dense 후보 안 청크의 최고 코사인
    // shortcut: 후보 수 10은 HybridRetriever.CANDIDATES(패키지 전용)를 그대로 옮긴 값. 그 값이 바뀌면 같이 바꾸기
    private void recordTopCosine(CosineTable table, Mode mode, EvalQuestion q, Long versionId, SearchResult hybrid) {
        List<Long> topIds = hybrid.chunks().stream().map(RetrievedChunk::chunkId).toList();
        OptionalDouble cosine = EvalScoring.topCosine(topIds, denseRetriever.search(versionId, q.question(), 10));
        table.record(mode, q.kind(), cosine);
        // 질문별 상세 (표가 길어지지 않게 로그로)
        System.out.println("[eval-cosine] " + mode + " " + q.id() + " " + q.kind() + " "
            + (cosine.isPresent() ? "%.4f".formatted(cosine.getAsDouble()) : "없음"));
    }

    private static List<Pages> pagesOfHits(List<SearchHit> hits, Map<Long, Pages> pagesOf) {
        return hits.stream().map(h -> pagesOf.get(h.chunkId())).toList();
    }

    // 평가용 고객 1명 (회원·워크스페이스·챗봇·상담방·작업·제출본). 값은 모두 가짜
    private void insertCustomer() {
        jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES ('test', ?, 'eval@example.com', 'CLIENT', 'ACTIVE')",
            UUID.randomUUID().toString());
        memberId = lastId();
        jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        workspaceId = lastId();
        jdbc.update("INSERT INTO bots (workspace_id, public_id, lifecycle) VALUES (?, ?, 'ISSUED')", workspaceId, UUID.randomUUID().toString());
        botId = lastId();
        jdbc.update("INSERT INTO support_rooms (workspace_id, bot_id, type, status, last_activity_at) VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))",
            workspaceId, botId);
        roomId = lastId();
        jdbc.update("INSERT INTO production_jobs (room_id, bot_id, kind, status) VALUES (?, ?, 'INITIAL', 'PAID')", roomId, botId);
        jobId = lastId();
        jdbc.update("""
            INSERT INTO submissions (job_id, version, object_key, filename, size_bytes, page_count,
                                     sha256, site_name, contact_text, submitted_by)
            VALUES (?, 1, ?, 'eval.pdf', 1000, 10, ?, '평가 상점', '02-000-0000', ?)
            """, jobId, UUID.randomUUID().toString(), new byte[32], memberId);
        submissionId = lastId();
    }

    // 같은 챗봇의 버전 번호 1, 2, 3 ... (bot_id + version은 겹치면 안 됨)
    // 모델 이름·차원은 지금 임베딩 클라이언트 값 → embedAndSave의 모델 일치 검사를 통과
    private Long insertVersion() {
        jdbc.update("""
            INSERT INTO knowledge_versions (bot_id, submission_id, version, status, embedding_model, dimension, chunk_config)
            VALUES (?, ?, ?, 'READY', ?, ?, '{}')
            """, botId, submissionId, versionIds.size() + 1, embeddingClient.modelId(), embeddingClient.dimension());
        Long id = lastId();
        versionIds.add(id);
        return id;
    }

    @AfterEach
    void tearDown() {
        for (Long versionId : versionIds) {
            jdbc.update("DELETE FROM chunks WHERE knowledge_version_id = ?", versionId);
            jdbc.update("DELETE FROM knowledge_versions WHERE id = ?", versionId);
        }
        jdbc.update("DELETE FROM submissions WHERE id = ?", submissionId);
        jdbc.update("DELETE FROM production_jobs WHERE id = ?", jobId);
        jdbc.update("DELETE FROM support_rooms WHERE id = ?", roomId);
        jdbc.update("DELETE FROM bots WHERE id = ?", botId);
        jdbc.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
        jdbc.update("DELETE FROM members WHERE id = ?", memberId);
    }

    private Long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
