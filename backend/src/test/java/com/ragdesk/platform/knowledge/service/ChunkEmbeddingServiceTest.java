package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.external.ai.EmbeddingClient;
import com.ragdesk.platform.global.external.ai.FakeEmbeddingClient;
import com.ragdesk.platform.knowledge.chunk.ChunkDraft;
import com.ragdesk.platform.knowledge.embedding.EmbeddingCodec;
import com.ragdesk.platform.knowledge.repository.ChunkRepository;
import com.ragdesk.platform.knowledge.repository.GenerationRunRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

// 청크 임베딩·저장 (#44). 정상 경우는 FakeEmbeddingClient 결과를 그대로 돌려주고, 이상한 결과는 Mock으로 만듦. Docker 필요
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class ChunkEmbeddingServiceTest {

    private final FakeEmbeddingClient fake = new FakeEmbeddingClient();

    @MockitoBean EmbeddingClient embeddingClient;
    @Autowired ChunkEmbeddingService chunkEmbeddingService;
    @Autowired ChunkRepository chunkRepository;
    @Autowired GenerationRunRepository generationRunRepository;
    @Autowired GenerationService generationService;
    @Autowired ChatbotService chatbotService;
    @Autowired JdbcTemplate jdbc;

    private Long versionId;

    private final List<ChunkDraft> drafts = List.of(
            new ChunkDraft(0, "제1장 > 제1조", 1, 1, "제1조 (목적) 이 약관은 서비스 조건을 정한다."),
            new ChunkDraft(1, "", 2, 2, "머리말 없는 본문"));

    @BeforeEach
    void setUp() {
        // 버전을 만들 때 클라이언트의 모델·차원을 기록하므로 Mock에도 Fake 값을 줌
        given(embeddingClient.modelId()).willReturn(fake.modelId());
        given(embeddingClient.dimension()).willReturn(FakeEmbeddingClient.DIMENSION);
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

    // 제목 경로 + 본문으로 한 번에 임베딩하고, 청크마다 그 벡터가 저장됨
    @Test
    void 청크를_한_번에_임베딩해_저장한다() {
        List<String> inputs = List.of("제1장 > 제1조\n제1조 (목적) 이 약관은 서비스 조건을 정한다.", "머리말 없는 본문");
        given(embeddingClient.embedDocuments(inputs)).willReturn(fake.embedDocuments(inputs));

        chunkEmbeddingService.embedAndSave(versionId, drafts);

        assertThat(chunkRepository.findAll())
                .filteredOn(c -> c.getKnowledgeVersionId().equals(versionId))
                .hasSize(2)
                .allSatisfy(c -> assertThat(EmbeddingCodec.toFloats(c.getEmbedding()))
                        .containsExactly(fake.embedQuery(inputs.get(c.getOrdinal()))));
    }

    @Test
    void 청크가_없으면_임베딩을_부르지_않는다() {
        assertThat(chunkEmbeddingService.embedAndSave(versionId, List.of())).isEmpty();

        then(embeddingClient).should(never()).embedDocuments(anyList());
    }

    @Test
    void 벡터_개수가_청크_수와_다르면_실패하고_저장하지_않는다() {
        given(embeddingClient.embedDocuments(anyList())).willReturn(List.of(fake.embedQuery("하나만")));

        assertEmbeddingInvalid();
    }

    @Test
    void 벡터_차원이_버전_기록과_다르면_실패한다() {
        given(embeddingClient.embedDocuments(anyList())).willReturn(List.of(new float[] {1f}, new float[] {1f}));

        assertEmbeddingInvalid();
    }

    @Test
    void 영벡터가_섞이면_실패하고_하나도_저장하지_않는다() {
        given(embeddingClient.embedDocuments(anyList()))
                .willReturn(List.of(fake.embedQuery("정상"), new float[FakeEmbeddingClient.DIMENSION]));

        assertEmbeddingInvalid();
    }

    // 버전은 fake 모델로 만들었는데 지금 클라이언트는 다른 모델 → 호출 전에 실패
    @Test
    void 버전과_모델이_다르면_호출하지_않고_실패한다() {
        given(embeddingClient.modelId()).willReturn("other-model");

        assertFailsWith(ChunkEmbeddingService.EMBEDDING_MODEL_MISMATCH);
        then(embeddingClient).should(never()).embedDocuments(anyList());
    }

    // 외부 호출 실패(시간 초과·401·429 등)는 우리 쪽 검사 실패(EMBEDDING_INVALID)와 구분
    @Test
    void 임베딩_호출이_실패하면_EMBEDDING_FAILED() {
        given(embeddingClient.embedDocuments(anyList())).willThrow(new IllegalStateException("Voyage 임베딩 호출 실패: HTTP 429"));

        assertFailsWith(ChunkEmbeddingService.EMBEDDING_FAILED);
    }

    private void assertEmbeddingInvalid() {
        assertFailsWith(ChunkEmbeddingService.EMBEDDING_INVALID);
    }

    private void assertFailsWith(String code) {
        assertThatThrownBy(() -> chunkEmbeddingService.embedAndSave(versionId, drafts))
                .isInstanceOfSatisfying(GenerationFailure.class, e -> assertThat(e.code()).isEqualTo(code));
        assertThat(chunkRepository.findAll()).noneMatch(c -> c.getKnowledgeVersionId().equals(versionId));
    }

    private Long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
