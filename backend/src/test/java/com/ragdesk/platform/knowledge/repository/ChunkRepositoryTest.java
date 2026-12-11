package com.ragdesk.platform.knowledge.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.knowledge.chunk.ChunkDraft;
import com.ragdesk.platform.knowledge.embedding.EmbeddingCodec;
import com.ragdesk.platform.knowledge.entity.Chunk;
import com.ragdesk.platform.knowledge.service.GenerationService;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

// Chunk 엔티티 ↔ chunks 테이블 매핑(ddl-auto: validate)과 임베딩 BLOB 저장·복원. Docker 필요
// chunks.knowledge_version_id가 FK라 회원·챗봇·작업·제출본을 SQL로 만든 뒤 생성 등록으로 지식 버전을 얻음
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class ChunkRepositoryTest {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);

    @Autowired ChunkRepository chunkRepository;
    @Autowired KnowledgeVersionRepository knowledgeVersionRepository;
    @Autowired GenerationRunRepository generationRunRepository;
    @Autowired GenerationService generationService;
    @Autowired ChatbotService chatbotService;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager entityManager;

    private Long versionId;

    @BeforeEach
    void setUp() {
        jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')",
                "https://accounts.google.com", UUID.randomUUID().toString(), "test@example.com");
        Long memberId = lastId();
        jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        Long workspaceId = lastId();
        Long botId = chatbotService.createCandidateBot(workspaceId);
        jdbc.update("INSERT INTO support_rooms (workspace_id, bot_id, type, status, last_activity_at) VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))",
                workspaceId, botId);
        Long roomId = lastId();
        jdbc.update("INSERT INTO production_jobs (room_id, bot_id, kind, status) VALUES (?, ?, 'INITIAL', 'PAID')",
                roomId, botId);
        Long jobId = lastId();
        jdbc.update("""
                INSERT INTO submissions (job_id, version, object_key, filename, size_bytes, page_count,
                                         sha256, site_name, contact_text, submitted_by)
                VALUES (?, 1, ?, 'guide.pdf', 1000, 3, ?, '테스트 상점', '010-0000-0000', ?)
                """,
                jobId, UUID.randomUUID().toString(), new byte[32], memberId);
        Long submissionId = lastId();
        Long runId = generationService.enqueueGeneration(jobId, botId, submissionId);
        versionId = generationRunRepository.findById(runId).orElseThrow().getKnowledgeVersionId();
    }

    // 저장 후 DB에서 다시 읽어도 글·쪽수·벡터가 그대로
    @Test
    void 청크와_임베딩을_저장하고_그대로_읽는다() {
        float[] vector = {0.5f, -1.25f, 3f};
        ChunkDraft draft = new ChunkDraft(0, "제1장 > 제1조", 1, 2, "제1조 (목적) 이 약관은 서비스 조건을 정한다.");
        Long id = chunkRepository.save(Chunk.of(versionId, draft, vector, NOW)).getId();
        entityManager.flush();
        entityManager.clear(); // 1차 캐시를 비워 진짜 DB 값을 읽게 함

        Chunk saved = chunkRepository.findById(id).orElseThrow();

        assertThat(saved.getKnowledgeVersionId()).isEqualTo(versionId);
        assertThat(saved.getOrdinal()).isZero();
        assertThat(saved.getPageStart()).isEqualTo(1);
        assertThat(saved.getPageEnd()).isEqualTo(2);
        assertThat(saved.getHeadingPath()).isEqualTo("제1장 > 제1조");
        assertThat(saved.getContent()).isEqualTo(draft.content());
        assertThat(saved.getCreatedAt()).isEqualTo(NOW);
        assertThat(EmbeddingCodec.toFloats(saved.getEmbedding())).containsExactly(vector);
    }

    // NaN 벡터는 엔티티를 만들 때 거절 → DB까지 가지 않음
    @Test
    void NaN_벡터로는_청크를_만들_수_없다() {
        ChunkDraft draft = new ChunkDraft(0, "", 1, 1, "본문");

        assertThatThrownBy(() -> Chunk.of(versionId, draft, new float[] {Float.NaN}, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private Long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
