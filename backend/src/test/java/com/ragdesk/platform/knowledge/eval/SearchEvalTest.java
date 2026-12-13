package com.ragdesk.platform.knowledge.eval;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.external.ai.EmbeddingClient;
import com.ragdesk.platform.knowledge.chunk.ChunkDraft;
import com.ragdesk.platform.knowledge.chunk.ChunkProperties;
import com.ragdesk.platform.knowledge.chunk.Chunker;
import com.ragdesk.platform.knowledge.entity.Chunk;
import com.ragdesk.platform.knowledge.eval.EvalChunking.Mode;
import com.ragdesk.platform.knowledge.eval.EvalDataset.EvalQuestion;
import com.ragdesk.platform.knowledge.eval.EvalDataset.Kind;
import com.ragdesk.platform.knowledge.eval.EvalScoring.Pages;
import com.ragdesk.platform.knowledge.eval.EvalScoring.Search;
import com.ragdesk.platform.knowledge.eval.EvalScoring.Table;
import com.ragdesk.platform.knowledge.service.ChunkEmbeddingService;
import com.ragdesk.platform.knowledge.service.DenseRetriever;
import com.ragdesk.platform.knowledge.service.HybridRetriever;
import com.ragdesk.platform.knowledge.service.SearchHit;
import com.ragdesk.platform.knowledge.service.SparseRetriever;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

// #47 검색 품질 평가: 저장 → 검색 3가지 → 판정 → 결과표 (고객 질문 60개)
// 지금은 test 프로필의 FakeEmbeddingClient라 의미 검색 점수에 뜻이 없음 → 흐름과 표 모양만 확인
// 진짜 Voyage 측정은 4~5단계에서 (키가 있을 때만)
// @Transactional 롤백을 쓰지 않음: FULLTEXT는 커밋된 행만 검색 → 실제로 저장하고 끝나면 직접 지움 (HybridRetrieverTest와 같음)
//
// 실행 방법 (평소 test·CI에서는 건너뜀, 약 1분 + Docker 필요):
//   cd backend → $env:RUN_SEARCH_EVAL='true'; .\gradlew.bat test --tests '*SearchEvalTest*' --rerun
//   (--rerun: 환경 변수만 바꾸면 Gradle이 "바뀐 것 없음"으로 보고 테스트를 다시 안 돌릴 수 있어서)
// 키 여부(VOYAGE_API_KEY)로 켜지 않음: 이 PC처럼 키가 전역에 있으면 평소 test에서도 돌아 버리므로 명시적 스위치만
@EnabledIfEnvironmentVariable(named = "RUN_SEARCH_EVAL", matches = "true")
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class SearchEvalTest {

    @Autowired Chunker chunker;
    @Autowired ChunkProperties chunkProperties;   // application.yml의 rag.chunk (운영과 같은 값)
    @Autowired EmbeddingClient embeddingClient;
    @Autowired ChunkEmbeddingService chunkEmbeddingService;
    @Autowired DenseRetriever denseRetriever;
    @Autowired SparseRetriever sparseRetriever;
    @Autowired HybridRetriever hybridRetriever;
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
    void 방식_3가지와_검색_3가지로_고객_질문을_채점해_결과표를_만든다() {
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
        for (EvalQuestion q : questions) {
            for (Mode mode : Mode.values()) {
                Long versionId = versionOf.get(mode).get(q.shop());
                for (Search search : Search.values()) {
                    List<Pages> top = top3(search, versionId, q.question(), pagesOf);
                    table.record(mode, search, q.shop(), EvalScoring.pass(top, q.expectedPages()));
                }
            }
        }

        String markdown = table.toMarkdown();
        System.out.println("[eval-search] Recall@3 (임베딩: " + embeddingClient.modelId() + ")\n" + markdown);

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

    // 검색 1번 → 상위 3개 청크의 쪽 범위
    private List<Pages> top3(Search search, Long versionId, String question, Map<Long, Pages> pagesOf) {
        return switch (search) {
            case DENSE -> pagesOfHits(denseRetriever.search(versionId, question, 3), pagesOf);
            case SPARSE -> pagesOfHits(sparseRetriever.search(versionId, question, 3), pagesOf);
            // settingId는 아직 쓰지 않는 값(HybridRetriever shortcut) → null. 최종 3개(TOP_K)를 그대로 받음
            case HYBRID -> hybridRetriever.search(versionId, null, question).chunks().stream()
                .map(c -> new Pages(c.pageStart(), c.pageEnd()))
                .toList();
        };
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
