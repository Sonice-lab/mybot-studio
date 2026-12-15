package com.ragdesk.platform.application.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.external.storage.LocalFileStorage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ProductionJobSubmissionControllerTest {

    private static final String URL = "/api/v1/production-jobs/{jobId}/submissions";

    private static final String VALID_METADATA = """
        {
          "siteName": "테스트 상점",
          "contactText": "고객센터",
          "testQuestions": [
            "배송 기간은?", "환불 되나요?", "영업시간은?", "주차 되나요?", "예약 방법은?"
          ]
        }
        """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoSpyBean
    private LocalFileStorage fileStorage;

    private TransactionTemplate transaction;
    private Long customerId;
    private Long adminId;
    private Long otherCustomerId;
    private Long otherWorkspaceId;
    private Long workspaceId;
    private Long botId;
    private Long roomId;
    private Long jobId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {
            customerId = insertMember("CLIENT");
            adminId = insertMember("ADMIN");
            otherCustomerId = insertMember("CLIENT");
            workspaceId = insertWorkspace(customerId);
            otherWorkspaceId = insertWorkspace(otherCustomerId);
            botId = chatbotService.createCandidateBot(workspaceId);

            jdbcTemplate.update("""
                INSERT INTO support_rooms (
                    workspace_id, bot_id, type, status,
                    assigned_admin_id, last_activity_at
                )
                VALUES (?, ?, 'PRODUCTION', 'OPEN', ?, NOW(6))
                """, workspaceId, botId, adminId);
            roomId = lastInsertedId();

            jdbcTemplate.update("""
                INSERT INTO production_jobs (
                    room_id, bot_id, kind, status, open_slot
                )
                VALUES (?, ?, 'INITIAL', 'SUBMISSION_REQUIRED', 1)
                """, roomId, botId);
            jobId = lastInsertedId();
        });
    }

    @AfterEach
    void cleanUp() {
        if (jobId == null) {
            return;
        }

        List<String> objectKeys = jdbcTemplate.queryForList(
            "SELECT object_key FROM submissions WHERE job_id = ?",
            String.class, jobId
        );

        try {
            for (String objectKey : objectKeys) {
                fileStorage.delete(objectKey);
            }
        } finally {
            transaction.executeWithoutResult(status -> {
                jdbcTemplate.update("""
                    DELETE FROM notifications
                    WHERE target_type = 'PRODUCTION_JOB' AND target_id = ?
                    """, jobId);
                jdbcTemplate.update("DELETE FROM work_events WHERE job_id = ?", jobId);
                jdbcTemplate.update("""
                    DELETE question
                    FROM test_questions question
                    JOIN submissions submission ON submission.id = question.submission_id
                    WHERE submission.job_id = ?
                    """, jobId);

                // 작업과 제출본이 서로 참조하므로 현재 제출본 포인터부터 해제한다.
                jdbcTemplate.update("""
                    UPDATE production_jobs SET current_submission_id = NULL WHERE id = ?
                    """, jobId);
                jdbcTemplate.update("DELETE FROM submissions WHERE job_id = ?", jobId);
                jdbcTemplate.update("DELETE FROM production_jobs WHERE id = ?", jobId);
                jdbcTemplate.update("DELETE FROM support_rooms WHERE id = ?", roomId);
                jdbcTemplate.update("DELETE FROM bots WHERE id = ?", botId);
                jdbcTemplate.update(
                    "DELETE FROM workspaces WHERE id IN (?, ?)",
                    workspaceId, otherWorkspaceId
                );
                jdbcTemplate.update(
                    "DELETE FROM members WHERE id IN (?, ?, ?)",
                    customerId, adminId, otherCustomerId
                );
            });
        }
    }

    @Test
    void 소유_고객이_PDF를_제출하면_버전_1과_저장된_질문을_반환한다() throws Exception {
        byte[] original = textPdf();

        ResultActions response = mockMvc.perform(submissionRequest(
                customerId, VALID_METADATA, pdfPart(original)
            ))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.jobId").value(jobId.toString()))
            .andExpect(jsonPath("$.data.roomId").value(roomId.toString()))
            .andExpect(jsonPath("$.data.version").value(1))
            .andExpect(jsonPath("$.data.fileName").value("guide.pdf"))
            .andExpect(jsonPath("$.data.pageCount").value(1))
            .andExpect(jsonPath("$.data.testQuestions.length()").value(5))
            .andExpect(jsonPath("$.data.objectKey").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.sha256").doesNotHaveJsonPath());

        StoredSubmission saved = jdbcTemplate.queryForObject("""
            SELECT id, object_key, version, submitted_by
            FROM submissions
            WHERE job_id = ?
            """, (row, rowNumber) -> new StoredSubmission(
            row.getLong("id"),
            row.getString("object_key"),
            row.getInt("version"),
            row.getLong("submitted_by")
        ), jobId);

        assertThat(saved).isNotNull();
        assertThat(saved.version()).isEqualTo(1);
        assertThat(saved.submittedBy()).isEqualTo(customerId);
        response.andExpect(jsonPath("$.data.id").value(Long.toString(saved.id())));

        List<Long> questionIds = jdbcTemplate.queryForList("""
            SELECT id
            FROM test_questions
            WHERE submission_id = ? AND author_id = ?
            ORDER BY id ASC
            """, Long.class, saved.id(), customerId);

        assertThat(questionIds).hasSize(5);
        for (int i = 0; i < questionIds.size(); i++) {
            String path = "$.data.testQuestions[" + i + "]";

            response
                .andExpect(jsonPath(path + ".id").value(questionIds.get(i).toString()))
                .andExpect(jsonPath(path + ".kind").value("CUSTOMER"))
                .andExpect(jsonPath(path + ".enabled").value(true))
                .andExpect(jsonPath(path + ".expectedPages").hasJsonPath())
                .andExpect(jsonPath(path + ".expectedPages").value(nullValue()));
        }

        assertJob("REVIEWING", saved.id());

        String eventKey = "SUBMISSION_RECEIVED:submission:" + saved.id();
        assertThat(jdbcTemplate.queryForList("""
            SELECT event_key
            FROM work_events
            WHERE job_id = ?
              AND actor_id = ?
              AND type = 'SUBMISSION_RECEIVED'
              AND from_status = 'SUBMISSION_REQUIRED'
              AND to_status = 'REVIEWING'
            """, String.class, jobId, customerId)).containsExactly(eventKey);

        assertThat(jdbcTemplate.queryForList("""
            SELECT member_id
            FROM notifications
            WHERE target_type = 'PRODUCTION_JOB'
              AND target_id = ?
              AND type = 'SUBMISSION_COMPLETED'
              AND event_key = ?
            """, Long.class, jobId, eventKey)).containsExactly(adminId);

        try (InputStream stored = fileStorage.load(saved.objectKey())) {
            assertThat(stored.readAllBytes()).isEqualTo(original);
        }
    }

    @Test
    void 다른_고객의_작업에_제출하면_404를_반환한다() throws Exception {
        mockMvc.perform(submissionRequest(
                otherCustomerId, VALID_METADATA, pdfPart(textPdf())
            ))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

        assertNothingSubmitted("SUBMISSION_REQUIRED");
    }

    @Test
    void 자료_제출_요청_전에는_409를_반환한다() throws Exception {
        jdbcTemplate.update(
            "UPDATE production_jobs SET status = 'CONSULTING' WHERE id = ?", jobId
        );

        mockMvc.perform(submissionRequest(customerId, VALID_METADATA, pdfPart(textPdf())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        assertNothingSubmitted("CONSULTING");
    }

    @Test
    void PDF로_위장한_파일을_거절한다() throws Exception {
        byte[] invalid = "not a PDF".getBytes(StandardCharsets.US_ASCII);

        mockMvc.perform(submissionRequest(customerId, VALID_METADATA, pdfPart(invalid)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_PDF"));

        assertNothingSubmitted("SUBMISSION_REQUIRED");
    }

    @Test
    void 파일_파트가_두_개면_거절한다() throws Exception {
        byte[] pdf = textPdf();

        mockMvc.perform(submissionRequest(
                customerId, VALID_METADATA, pdfPart(pdf), pdfPart(pdf)
            ))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        assertNothingSubmitted("SUBMISSION_REQUIRED");
    }

    @Test
    void 질문이_네_개면_필드_오류를_반환한다() throws Exception {
        String metadata = """
            {
              "siteName": "테스트 상점",
              "contactText": "고객센터",
              "testQuestions": ["1", "2", "3", "4"]
            }
            """;

        mockMvc.perform(submissionRequest(customerId, metadata, pdfPart(textPdf())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.fieldErrors[0].field").value("testQuestions"));

        assertNothingSubmitted("SUBMISSION_REQUIRED");
    }

    private MockMultipartHttpServletRequestBuilder submissionRequest(
        Long userId,
        String metadata,
        MockMultipartFile... files
    ) {
        MockMultipartHttpServletRequestBuilder request = multipart(URL, jobId);

        for (MockMultipartFile file : files) {
            request.file(file);
        }

        request.file(new MockMultipartFile(
            "metadata", "", "application/json",
            metadata.getBytes(StandardCharsets.UTF_8)
        ));
        request.with(csrf());
        request.header("X-Dev-User-Id", userId.toString());
        request.header("X-Dev-Role", "CLIENT");
        return request;
    }

    private void assertNothingSubmitted(String expectedStatus) {
        assertJob(expectedStatus, null);

        assertThat(jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM submissions WHERE job_id = ?", Long.class, jobId
        )).isZero();

        verify(fileStorage, never()).store(anyString(), any(InputStream.class));
    }

    private void assertJob(String expectedStatus, Long expectedSubmissionId) {
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM production_jobs WHERE id = ?", String.class, jobId
        )).isEqualTo(expectedStatus);

        assertThat(jdbcTemplate.queryForObject(
            "SELECT current_submission_id FROM production_jobs WHERE id = ?",
            Long.class, jobId
        )).isEqualTo(expectedSubmissionId);
    }

    private MockMultipartFile pdfPart(byte[] content) {
        return new MockMultipartFile("file", "guide.pdf", "application/pdf", content);
    }

    private byte[] textPdf() throws IOException {
        try (
            PDDocument document = new PDDocument();
            ByteArrayOutputStream output = new ByteArrayOutputStream()
        ) {
            PDPage page = new PDPage();
            document.addPage(page);

            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(50, 700);
                content.showText("Submission guide");
                content.endText();
            }

            document.save(output);
            return output.toByteArray();
        }
    }

    private Long insertMember(String role) {
        String subject = UUID.randomUUID().toString();

        jdbcTemplate.update("""
            INSERT INTO members (issuer, subject, email, role, status)
            VALUES (?, ?, ?, ?, 'ACTIVE')
            """, "https://accounts.google.com", subject, subject + "@example.com", role);

        return lastInsertedId();
    }

    private Long insertWorkspace(Long memberId) {
        jdbcTemplate.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        return lastInsertedId();
    }

    private Long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private record StoredSubmission(long id, String objectKey, int version, long submittedBy) {}
}
