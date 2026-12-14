package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.external.ai.FakeEmbeddingClient;
import com.ragdesk.platform.knowledge.chunk.ChunkDraft;
import com.ragdesk.platform.knowledge.entity.Chunk;
import com.ragdesk.platform.knowledge.repository.ChunkRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

// 하이브리드 검색 전체 흐름 (#44 HybridRetriever). Fake 임베딩 + MySQL FULLTEXT. Docker 필요
// @Transactional 롤백을 쓰지 않음: FULLTEXT는 커밋된 행만 검색 → 실제로 커밋하고 끝나면 직접 지움
// 두 고객 = 서로 다른 챗봇의 지식 버전 (AC-13·14). 데이터는 가상 약관 문장
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class HybridRetrieverTest {

    private static final Long SETTING_ID = null; // 설정 형식 미정이라 지금은 쓰지 않음
    private static final String REFUND = "제3조 (환불) 구매 후 7일 이내에 환불을 요청할 수 있다.";

    private final FakeEmbeddingClient fake = new FakeEmbeddingClient();

    @Autowired HybridRetriever hybridRetriever;
    @Autowired ChunkRepository chunkRepository;
    @Autowired JdbcTemplate jdbc;

    private Customer a;
    private Customer b;
    private Long refundChunkA;
    private Long refundChunkB;

    // 고객 1명 = 회원·워크스페이스·챗봇·작업·제출본·지식 버전 (FK 순서대로 만들고 역순으로 지움)
    private record Customer(Long memberId, Long workspaceId, Long botId, Long roomId, Long jobId, Long submissionId, Long versionId) {}

    @BeforeEach
    void setUp() {
        a = insertCustomer();
        b = insertCustomer();
        refundChunkA = save(a.versionId(), 0, REFUND);
        save(a.versionId(), 1, "제13조 (배송) 주문 후 3일 이내에 출고한다.");
        save(a.versionId(), 2, "제5조 (회원) 회원 정보는 마이페이지에서 바꿀 수 있다.");
        save(a.versionId(), 3, "제7조 (포인트) 포인트는 결제 금액의 1%가 쌓인다.");
        refundChunkB = save(b.versionId(), 0, REFUND); // B 고객도 같은 문장을 가짐
        save(b.versionId(), 1, "제9조 (교환) 교환은 수령 후 14일 이내에 가능하다.");
    }

    @AfterEach
    void tearDown() {
        for (Customer c : new Customer[] {a, b}) {
            jdbc.update("DELETE FROM chunks WHERE knowledge_version_id = ?", c.versionId());
            jdbc.update("DELETE FROM knowledge_versions WHERE id = ?", c.versionId());
            jdbc.update("DELETE FROM submissions WHERE id = ?", c.submissionId());
            jdbc.update("DELETE FROM production_jobs WHERE id = ?", c.jobId());
            jdbc.update("DELETE FROM support_rooms WHERE id = ?", c.roomId());
            jdbc.update("DELETE FROM bots WHERE id = ?", c.botId());
            jdbc.update("DELETE FROM workspaces WHERE id = ?", c.workspaceId());
            jdbc.update("DELETE FROM members WHERE id = ?", c.memberId());
        }
    }

    // 의미(같은 문장 → 코사인 1)와 키워드(환불·제3조) 모두 1등인 청크가 맨 위
    @Test
    void 두_검색_모두_맞는_청크가_1등이고_본문까지_준다() {
        HybridRetriever.SearchResult result = hybridRetriever.search(a.versionId(), SETTING_ID, REFUND);

        assertThat(result.chunks()).hasSize(HybridRetriever.TOP_K);
        HybridRetriever.RetrievedChunk first = result.chunks().get(0);
        assertThat(first.chunkId()).isEqualTo(refundChunkA);
        assertThat(first.content()).isEqualTo(REFUND);
        assertThat(first.pageStart()).isEqualTo(1);
        assertThat(result.evidenceSufficient()).isTrue();
    }

    // AC-13·14: 같은 문장이 B 고객 자료에 있어도 A 버전 검색에는 절대 안 나옴 (반대도 마찬가지)
    @Test
    void 다른_고객_청크는_절대_나오지_않는다() {
        assertThat(hybridRetriever.search(a.versionId(), SETTING_ID, REFUND).chunks())
                .extracting(HybridRetriever.RetrievedChunk::chunkId)
                .doesNotContain(refundChunkB);
        assertThat(hybridRetriever.search(b.versionId(), SETTING_ID, REFUND).chunks())
                .extracting(HybridRetriever.RetrievedChunk::chunkId)
                .contains(refundChunkB)
                .doesNotContain(refundChunkA);
    }

    @Test
    void 같은_질문이면_같은_결과다() {
        String question = "환불은 며칠 안에 해야 하나요?";

        assertThat(hybridRetriever.search(a.versionId(), SETTING_ID, question))
                .isEqualTo(hybridRetriever.search(a.versionId(), SETTING_ID, question));
    }

    @Test
    void 빈_질문은_근거_없음() {
        HybridRetriever.SearchResult result = hybridRetriever.search(a.versionId(), SETTING_ID, "  ");

        assertThat(result.chunks()).isEmpty();
        assertThat(result.evidenceSufficient()).isFalse();
    }

    private Customer insertCustomer() {
        jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES ('test', ?, 'hybrid@example.com', 'CLIENT', 'ACTIVE')",
                UUID.randomUUID().toString());
        Long memberId = lastId();
        jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        Long workspaceId = lastId();
        jdbc.update("INSERT INTO bots (workspace_id, public_id, lifecycle) VALUES (?, ?, 'ISSUED')", workspaceId, UUID.randomUUID().toString());
        Long botId = lastId();
        jdbc.update("INSERT INTO support_rooms (workspace_id, bot_id, type, status, last_activity_at) VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))",
                workspaceId, botId);
        Long roomId = lastId();
        jdbc.update("INSERT INTO production_jobs (room_id, bot_id, kind, status) VALUES (?, ?, 'INITIAL', 'PAID')", roomId, botId);
        Long jobId = lastId();
        jdbc.update("""
                INSERT INTO submissions (job_id, version, object_key, filename, size_bytes, page_count,
                                         sha256, site_name, contact_text, submitted_by)
                VALUES (?, 1, ?, 'guide.pdf', 1000, 3, ?, '테스트 상점', '010-0000-0000', ?)
                """, jobId, UUID.randomUUID().toString(), new byte[32], memberId);
        Long submissionId = lastId();
        jdbc.update("""
                INSERT INTO knowledge_versions (bot_id, submission_id, version, status, embedding_model, dimension, chunk_config)
                VALUES (?, ?, 1, 'READY', ?, ?, '{}')
                """, botId, submissionId, fake.modelId(), FakeEmbeddingClient.DIMENSION);
        return new Customer(memberId, workspaceId, botId, roomId, jobId, submissionId, lastId());
    }

    // AC-15: 상품 코드 질문 → 하이브리드 최종 결과에서도 그 코드 청크가 1등
    @Test
    void 상품_코드로_그_코드_청크를_1등으로_찾는다() {
        Long target = save(a.versionId(), 10, "상품코드 SKU-2041 은 주문 제작 상품이라 교환과 반품이 불가하다.");
        save(a.versionId(), 11, "상품코드 SKU-2014 는 수령 후 7일 이내에 교환할 수 있다.");

        HybridRetriever.SearchResult result = hybridRetriever.search(a.versionId(), SETTING_ID, "SKU-2041 교환 돼요?");

        assertThat(result.chunks().get(0).chunkId()).isEqualTo(target);
    }

    private Long save(Long versionId, int ordinal, String content) {
        Chunk chunk = Chunk.of(versionId, new ChunkDraft(ordinal, "", 1, 1, content), fake.embedQuery(content), Instant.now());
        return chunkRepository.save(chunk).getId();
    }

    private Long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
