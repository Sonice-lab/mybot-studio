package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.external.storage.FileStorage;
import com.ragdesk.platform.knowledge.entity.Chunk;
import com.ragdesk.platform.knowledge.entity.GenerationRun;
import com.ragdesk.platform.knowledge.entity.GenerationRunStatus;
import com.ragdesk.platform.knowledge.entity.KnowledgeVersion;
import com.ragdesk.platform.knowledge.entity.KnowledgeVersionStatus;
import com.ragdesk.platform.knowledge.pdf.PdfBoxTextExtractor;
import com.ragdesk.platform.knowledge.pdf.PdfTextExtractor;
import com.ragdesk.platform.knowledge.repository.ChunkRepository;
import com.ragdesk.platform.knowledge.repository.GenerationRunRepository;
import com.ragdesk.platform.knowledge.repository.KnowledgeVersionRepository;
import jakarta.persistence.EntityManager;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * #35 실제 PDF 추출기와 #42 생성 워커의 연결을 검증한다.
 * #43 청커가 받은 페이지 범위와 #42가 저장한 실패 페이지 수까지 확인한다.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class GenerationWorkerPdfIntegrationTest {

    private static final String DELIVERY_TEXT =
        "Delivery takes three business days.";
    private static final String REFUND_TEXT =
        "Refund requests are accepted within seven days.";

    @Autowired
    private PdfTextExtractor pdfTextExtractor;

    @Autowired
    private FileStorage fileStorage;

    @Autowired
    private GenerationWorker generationWorker;

    @Autowired
    private GenerationService generationService;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private GenerationRunRepository generationRunRepository;

    @Autowired
    private KnowledgeVersionRepository knowledgeVersionRepository;

    @Autowired
    private ChunkRepository chunkRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Test
    void extractsStoredPdfAndPersistsFailedPageCountAndChunkPageRange()
        throws IOException, NoSuchAlgorithmException {
        assertThat(pdfTextExtractor).isInstanceOf(PdfBoxTextExtractor.class);

        byte[] pdf = createPdf();
        String objectKey = "pdf-worker-integration-" + UUID.randomUUID() + ".pdf";
        Long runId = prepareGeneration(objectKey, pdf);

        try (ByteArrayInputStream source = new ByteArrayInputStream(pdf)) {
            fileStorage.store(objectKey, source);

            generationWorker.run(runId);

            entityManager.flush();
            entityManager.clear();

            GenerationRun run = generationRunRepository.findById(runId).orElseThrow();
            assertThat(run.getStatus())
                .as("생성 실행 상태. 실패 코드: %s", run.getErrorCode())
                .isEqualTo(GenerationRunStatus.SUCCEEDED);

            Long versionId = run.getKnowledgeVersionId();
            KnowledgeVersion version = knowledgeVersionRepository
                .findById(versionId)
                .orElseThrow();
            assertThat(version.getStatus()).isEqualTo(KnowledgeVersionStatus.READY);
            assertThat(version.getFailedPages()).isEqualTo(1);

            List<Long> chunkIds = chunkRepository.findVectors(versionId).stream()
                .map(ChunkRepository.VectorRow::getId)
                .toList();
            assertThat(chunkIds).isNotEmpty();

            List<Chunk> chunks = chunkRepository.findByKnowledgeVersionIdAndIdIn(
                versionId, chunkIds
            );
            assertThat(chunks).anySatisfy(chunk ->
                assertThat(chunk.getContent()).contains(DELIVERY_TEXT)
            );
            assertThat(chunks).anySatisfy(chunk -> {
                assertThat(chunk.getContent()).contains(REFUND_TEXT);
                assertThat(chunk.getPageEnd()).isEqualTo(3);
            });
        } finally {
            fileStorage.delete(objectKey);
        }
    }

    private Long prepareGeneration(String objectKey, byte[] pdf)
        throws NoSuchAlgorithmException {
        jdbcTemplate.update(
            """
            INSERT INTO members (issuer, subject, email, role, status)
            VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')
            """,
            "https://accounts.google.com",
            UUID.randomUUID().toString(),
            "pdf-worker-test@example.com"
        );
        Long memberId = lastId();

        jdbcTemplate.update(
            "INSERT INTO workspaces (member_id) VALUES (?)",
            memberId
        );
        Long workspaceId = lastId();
        Long botId = chatbotService.createCandidateBot(workspaceId);

        jdbcTemplate.update(
            """
            INSERT INTO support_rooms
                (workspace_id, bot_id, type, status, last_activity_at)
            VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))
            """,
            workspaceId,
            botId
        );
        Long roomId = lastId();

        jdbcTemplate.update(
            """
            INSERT INTO production_jobs (room_id, bot_id, kind, status)
            VALUES (?, ?, 'INITIAL', 'PAID')
            """,
            roomId,
            botId
        );
        Long jobId = lastId();

        byte[] sha256 = MessageDigest.getInstance("SHA-256").digest(pdf);
        jdbcTemplate.update(
            """
            INSERT INTO submissions
                (job_id, version, object_key, filename, size_bytes, page_count,
                 sha256, site_name, contact_text, submitted_by)
            VALUES (?, 1, ?, 'guide.pdf', ?, 3, ?, '테스트 상점', '010-0000-0000', ?)
            """,
            jobId,
            objectKey,
            pdf.length,
            sha256,
            memberId
        );
        Long submissionId = lastId();

        return generationService.enqueueGeneration(jobId, botId, submissionId);
    }

    private Long lastId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private static byte[] createPdf() throws IOException {
        try (PDDocument document = new PDDocument()) {
            addTextPage(document, DELIVERY_TEXT);
            document.addPage(new PDPage());
            addTextPage(document, REFUND_TEXT);

            ByteArrayOutputStream output = new ByteArrayOutputStream();
            document.save(output);
            return output.toByteArray();
        }
    }

    private static void addTextPage(PDDocument document, String text) throws IOException {
        PDPage page = new PDPage();
        document.addPage(page);

        try (PDPageContentStream content = new PDPageContentStream(document, page)) {
            content.beginText();
            content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
            content.newLineAtOffset(50, 700);
            content.showText(text);
            content.endText();
        }
    }
}
