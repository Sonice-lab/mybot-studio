package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.external.ai.FakeEmbeddingClient;
import com.ragdesk.platform.knowledge.chunk.ChunkDraft;
import com.ragdesk.platform.knowledge.entity.Chunk;
import com.ragdesk.platform.knowledge.repository.ChunkRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

// 의미 검색 (#44 DenseRetriever). test 프로필의 FakeEmbeddingClient 사용 (같은 문장 = 같은 벡터). Docker 필요
// FULLTEXT와 달리 일반 조회라 @Transactional 롤백으로 충분. 데이터는 가상 약관 문장
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class DenseRetrieverTest {

    private static final int LIMIT = 10;
    private static final String REFUND = "제3조 (환불) 구매 후 7일 이내에 환불을 요청할 수 있다.";
    private static final String DELIVERY = "제13조 (배송) 주문 후 3일 이내에 출고한다.";
    private static final String MEMBER = "제5조 (회원) 회원 정보는 마이페이지에서 바꿀 수 있다.";

    private final FakeEmbeddingClient fake = new FakeEmbeddingClient();

    @Autowired DenseRetriever denseRetriever;
    @Autowired ChunkRepository chunkRepository;
    @Autowired JdbcTemplate jdbc;

    private Long botId;
    private Long submissionId;
    private Long versionA;
    private Long versionB;
    private Long refundChunkA;
    private Long refundChunkB;

    @BeforeEach
    void setUp() {
        jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES ('test', ?, 'dense@example.com', 'CLIENT', 'ACTIVE')",
                UUID.randomUUID().toString());
        Long memberId = lastId();
        jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        Long workspaceId = lastId();
        jdbc.update("INSERT INTO bots (workspace_id, public_id, lifecycle) VALUES (?, ?, 'ISSUED')", workspaceId, UUID.randomUUID().toString());
        botId = lastId();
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
        submissionId = lastId();
        versionA = insertVersion(1);
        versionB = insertVersion(2);

        refundChunkA = save(versionA, 0, REFUND);
        save(versionA, 1, DELIVERY);
        save(versionA, 2, MEMBER);
        refundChunkB = save(versionB, 0, REFUND); // 같은 문장이지만 다른 버전
    }

    // Fake는 같은 문장에 같은 벡터를 주므로, 질문이 청크 문장과 같으면 코사인 1.0으로 1등
    @Test
    void 가장_비슷한_청크가_1등이다() {
        List<SearchHit> hits = denseRetriever.search(versionA, REFUND, LIMIT);

        assertThat(hits.get(0).chunkId()).isEqualTo(refundChunkA);
        assertThat(hits.get(0).rank()).isEqualTo(1);
        assertThat(hits.get(0).score()).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-6));
    }

    // AC-13·14: 같은 문장이 다른 버전에 있어도 그 청크는 안 나옴
    @Test
    void 다른_버전의_청크는_나오지_않는다() {
        assertThat(denseRetriever.search(versionA, REFUND, LIMIT))
                .extracting(SearchHit::chunkId)
                .hasSize(3)
                .doesNotContain(refundChunkB);
        assertThat(denseRetriever.search(versionB, REFUND, LIMIT))
                .extracting(SearchHit::chunkId)
                .containsExactly(refundChunkB);
    }

    @Test
    void 같은_질문이면_같은_순위다() {
        List<SearchHit> first = denseRetriever.search(versionA, "환불은 언제까지 되나요?", LIMIT);
        List<SearchHit> second = denseRetriever.search(versionA, "환불은 언제까지 되나요?", LIMIT);

        assertThat(second).isEqualTo(first);
    }

    @Test
    void 순위는_1부터_차례대로_매겨지고_limit만큼만_준다() {
        List<SearchHit> hits = denseRetriever.search(versionA, DELIVERY, 2);

        assertThat(hits).hasSize(2).extracting(SearchHit::rank).containsExactly(1, 2);
        assertThat(hits.get(0).score()).isGreaterThanOrEqualTo(hits.get(1).score());
    }

    @Test
    void 빈_질문은_빈_목록() {
        assertThat(denseRetriever.search(versionA, "  ", LIMIT)).isEmpty();
    }

    private Long insertVersion(int version) {
        jdbc.update("""
                INSERT INTO knowledge_versions (bot_id, submission_id, version, status, embedding_model, dimension, chunk_config)
                VALUES (?, ?, ?, 'READY', ?, ?, '{}')
                """, botId, submissionId, version, fake.modelId(), FakeEmbeddingClient.DIMENSION);
        return lastId();
    }

    private Long save(Long versionId, int ordinal, String content) {
        Chunk chunk = Chunk.of(versionId, new ChunkDraft(ordinal, "", 1, 1, content), fake.embedQuery(content), Instant.now());
        return chunkRepository.save(chunk).getId();
    }

    private Long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
