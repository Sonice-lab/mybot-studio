package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.knowledge.chunk.ChunkDraft;
import com.ragdesk.platform.knowledge.entity.Chunk;
import com.ragdesk.platform.knowledge.repository.ChunkRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

// 키워드 검색 (#44 SparseRetriever). Docker 필요
// @Transactional 롤백을 쓰지 않음: InnoDB FULLTEXT는 커밋된 행만 검색하므로 실제로 커밋하고 끝나면 직접 지움
// 데이터는 가상 약관 문장 (실제 약관·개인정보 아님)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class SparseRetrieverTest {

    private static final int LIMIT = 10;
    private static final float[] VECTOR = {1f, 0f};

    @Autowired SparseRetriever sparseRetriever;
    @Autowired ChunkRepository chunkRepository;
    @Autowired JdbcTemplate jdbc;

    private Long memberId;
    private Long workspaceId;
    private Long botId;
    private Long roomId;
    private Long jobId;
    private Long submissionId;
    private Long versionA;
    private Long versionB;
    private Long refundChunkA;
    private Long deliveryChunkA;
    private Long refundChunkB;

    @BeforeEach
    void setUp() {
        jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES ('test', ?, 'sparse@example.com', 'CLIENT', 'ACTIVE')",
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
                VALUES (?, 1, ?, 'guide.pdf', 1000, 3, ?, '테스트 상점', '010-0000-0000', ?)
                """, jobId, UUID.randomUUID().toString(), new byte[32], memberId);
        submissionId = lastId();
        // 같은 챗봇의 버전 1·2 = 서로 섞이면 안 되는 두 자료 (다른 고객 자료와 같은 조건: 버전 id만 다름)
        versionA = insertVersion(1);
        versionB = insertVersion(2);

        refundChunkA = save(versionA, 0, "제3조 (환불) 구매 후 7일 이내에 환불을 요청할 수 있다.");
        deliveryChunkA = save(versionA, 1, "제13조 (배송) 주문 후 3일 이내에 출고한다.");
        save(versionA, 2, "제5조 (회원) 회원 정보는 마이페이지에서 바꿀 수 있다.");
        refundChunkB = save(versionB, 0, "제3조 (환불) 다른 자료의 환불 조항이다.");
    }

    @AfterEach
    void tearDown() {
        // FK 역순으로 지움 (커밋된 데이터라 롤백되지 않음)
        jdbc.update("DELETE FROM chunks WHERE knowledge_version_id IN (?, ?)", versionA, versionB);
        jdbc.update("DELETE FROM knowledge_versions WHERE id IN (?, ?)", versionA, versionB);
        jdbc.update("DELETE FROM submissions WHERE id = ?", submissionId);
        jdbc.update("DELETE FROM production_jobs WHERE id = ?", jobId);
        jdbc.update("DELETE FROM support_rooms WHERE id = ?", roomId);
        jdbc.update("DELETE FROM bots WHERE id = ?", botId);
        jdbc.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
        jdbc.update("DELETE FROM members WHERE id = ?", memberId);
    }

    @Test
    void 조항_번호로_그_조항_청크를_1등으로_찾는다() {
        List<SearchHit> hits = sparseRetriever.search(versionA, "제3조 내용 알려줘", LIMIT);

        assertThat(hits).isNotEmpty();
        assertThat(hits.get(0).chunkId()).isEqualTo(refundChunkA);
        assertThat(hits.get(0).rank()).isEqualTo(1);
    }

    // AC-13·14: 같은 질문이라도 다른 버전의 청크는 절대 안 나옴
    @Test
    void 다른_버전의_청크는_나오지_않는다() {
        assertThat(sparseRetriever.search(versionA, "환불", LIMIT))
                .extracting(SearchHit::chunkId)
                .contains(refundChunkA)
                .doesNotContain(refundChunkB);
        assertThat(sparseRetriever.search(versionB, "환불", LIMIT))
                .extracting(SearchHit::chunkId)
                .containsExactly(refundChunkB);
    }

    @Test
    void 순위는_1부터_차례대로_매겨지고_limit만큼만_준다() {
        List<SearchHit> hits = sparseRetriever.search(versionA, "제3조 제13조 배송 환불", 2);

        assertThat(hits).hasSize(2).extracting(SearchHit::rank).containsExactly(1, 2);
        assertThat(hits).extracting(SearchHit::chunkId).containsExactlyInAnyOrder(refundChunkA, deliveryChunkA);
    }

    @Test
    void 맞는_단어가_없으면_빈_목록() {
        assertThat(sparseRetriever.search(versionA, "주차장 위치", LIMIT)).isEmpty();
    }

    @Test
    void 빈_질문이나_한_글자_질문은_빈_목록() {
        assertThat(sparseRetriever.search(versionA, "   ", LIMIT)).isEmpty();
        assertThat(sparseRetriever.search(versionA, "환", LIMIT)).isEmpty();
    }

    // BOOLEAN 모드 연산자(+ - * " ( ))가 섞여도 SQL 오류 없이 검색됨
    @Test
    void 특수문자가_섞여도_오류_없이_검색된다() {
        List<SearchHit> hits = sparseRetriever.search(versionA, "+환불* -\"제3조\" (취소)?", LIMIT);

        assertThat(hits).extracting(SearchHit::chunkId).contains(refundChunkA);
    }

    private Long insertVersion(int version) {
        jdbc.update("""
                INSERT INTO knowledge_versions (bot_id, submission_id, version, status, embedding_model, dimension, chunk_config)
                VALUES (?, ?, ?, 'READY', 'fake', 2, '{}')
                """, botId, submissionId, version);
        return lastId();
    }

    // AC-15: 상품 코드 질문 → 그 코드가 든 청크가 1등 (숫자 순서만 다른 비슷한 코드 SKU-2014보다 위)
    @Test
    void 상품_코드로_그_코드_청크를_1등으로_찾는다() {
        Long target = save(versionA, 10, "상품코드 SKU-2041 은 주문 제작 상품이라 교환과 반품이 불가하다.");
        Long similar = save(versionA, 11, "상품코드 SKU-2014 는 수령 후 7일 이내에 교환할 수 있다.");

        List<SearchHit> hits = sparseRetriever.search(versionA, "SKU-2041 교환 돼요?", LIMIT);

        assertThat(hits).extracting(SearchHit::chunkId).startsWith(target).contains(similar);
    }

    private Long save(Long versionId, int ordinal, String content) {
        return chunkRepository.save(Chunk.of(versionId, new ChunkDraft(ordinal, "", 1, 1, content), VECTOR, Instant.now())).getId();
    }

    private Long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
