package com.ragdesk.platform.application.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.external.storage.LocalFileStorage;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ProductionJobRevisionFlowTest {

    private static final String SUBMISSIONS_URL =
        "/api/v1/production-jobs/{jobId}/submissions";
    private static final String REVISION_URL =
        "/api/v1/production-jobs/{jobId}/revision-request";
    private static final String FILE_URL =
        "/api/v1/submissions/{submissionId}/file";

    private static final String REASON = "환불 조건이 포함된 PDF를 제출해 주세요.";

    private static final String METADATA = """
        {
          "siteName": "테스트 상점",
          "contactText": "고객센터",
          "testQuestions": [
            "배송 기간은?", "환불 되나요?", "영업시간은?",
            "주차 되나요?", "예약 방법은?"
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

    @MockitoSpyBean
    private NotificationService notificationService;

    private TransactionTemplate transaction;
    private Long customerId;
    private Long adminId;
    private Long workspaceId;
    private Long botId;
    private Long roomId;
    private Long jobId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {
            customerId = insertMember(Role.CLIENT);
            adminId = insertMember(Role.ADMIN);

            jdbcTemplate.update(
                "INSERT INTO workspaces (member_id) VALUES (?)", customerId
            );
            workspaceId = lastInsertedId();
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
                INSERT INTO production_jobs (room_id, bot_id, kind, status, open_slot)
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

                // 제출본을 삭제하기 전에 작업의 외래 키 참조를 해제한다.
                jdbcTemplate.update("""
                    UPDATE production_jobs SET current_submission_id = NULL WHERE id = ?
                    """, jobId);
                jdbcTemplate.update("DELETE FROM submissions WHERE job_id = ?", jobId);
                jdbcTemplate.update("DELETE FROM production_jobs WHERE id = ?", jobId);
                jdbcTemplate.update("DELETE FROM support_assignments WHERE room_id = ?", roomId);
                jdbcTemplate.update("DELETE FROM support_rooms WHERE id = ?", roomId);
                jdbcTemplate.update("DELETE FROM bots WHERE id = ?", botId);
                jdbcTemplate.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
                jdbcTemplate.update(
                    "DELETE FROM members WHERE id IN (?, ?)", customerId, adminId
                );
            });
        }
    }

    @Test
    void 보완_요청_후_재제출하면_두_버전의_PDF를_각각_열람할_수_있다()
        throws Exception {

        byte[] firstPdf = textPdf("Original guide");
        byte[] revisedPdf = textPdf("Revised guide with refund policy");

        Long firstId = submit("guide-v1.pdf", firstPdf, 1);
        assertJob("REVIEWING", firstId);

        mockMvc.perform(multipartSubmission("guide-v2.pdf", revisedPdf))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_STATE"));
        assertJob("REVIEWING", firstId);

        requestRevision();
        assertJob("REVISION_REQUIRED", firstId);
        assertRevisionRequestStored(firstId);

        Long revisedId = submit("guide-v2.pdf", revisedPdf, 2);
        assertThat(revisedId).isNotEqualTo(firstId);
        assertJob("REVIEWING", revisedId);

        assertThat(jdbcTemplate.queryForList("""
            SELECT id FROM submissions WHERE job_id = ? ORDER BY version ASC
            """, Long.class, jobId)).containsExactly(firstId, revisedId);

        assertThat(jdbcTemplate.queryForList("""
            SELECT event_key
            FROM work_events
            WHERE job_id = ?
              AND actor_id = ?
              AND type = 'SUBMISSION_RECEIVED'
              AND from_status = 'REVISION_REQUIRED'
              AND to_status = 'REVIEWING'
            """, String.class, jobId, customerId))
            .containsExactly("SUBMISSION_RECEIVED:submission:" + revisedId);

        mockMvc.perform(asUser(get(SUBMISSIONS_URL, jobId), customerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items.length()").value(2))
            .andExpect(jsonPath("$.data.items[0].id").value(revisedId.toString()))
            .andExpect(jsonPath("$.data.items[0].version").value(2))
            .andExpect(jsonPath("$.data.items[0].fileName").value("guide-v2.pdf"))
            .andExpect(jsonPath("$.data.items[1].id").value(firstId.toString()))
            .andExpect(jsonPath("$.data.items[1].version").value(1))
            .andExpect(jsonPath("$.data.items[1].fileName").value("guide-v1.pdf"));

        assertDownload(firstId, firstPdf);
        assertDownload(revisedId, revisedPdf);
    }

    @Test
    void 재제출_DB_롤백_시_이번_PDF만_삭제하고_이전_제출본은_보존한다()
        throws Exception {

        byte[] firstPdf = textPdf("Original guide");
        byte[] revisedPdf = textPdf("Revised guide");

        Long firstId = submit("guide-v1.pdf", firstPdf, 1);
        String firstKey = jdbcTemplate.queryForObject(
            "SELECT object_key FROM submissions WHERE id = ?",
            String.class, firstId
        );
        assertThat(firstKey).isNotBlank();

        requestRevision();
        assertJob("REVISION_REQUIRED", firstId);

        AtomicReference<String> failedObjectKey = new AtomicReference<>();
        AtomicReference<Long> failedSubmissionId = new AtomicReference<>();

        // 실제 업로드를 완료한 뒤 재제출 요청의 객체 키를 기록한다.
        doAnswer(invocation -> {
            invocation.callRealMethod();
            failedObjectKey.set(invocation.getArgument(0, String.class));
            return null;
        }).when(fileStorage).store(anyString(), any(InputStream.class));

        NotificationService notificationSpy =
            AopTestUtils.getUltimateTargetObject(notificationService);

        NotificationTarget target =
            new NotificationTarget(NotificationTargetType.PRODUCTION_JOB, jobId);

        doAnswer(invocation -> {
            invocation.callRealMethod();

            String uploadedKey = failedObjectKey.get();
            assertThat(uploadedKey).as("실패 주입 전 실제 업로드 키").isNotNull();

            // 롤백 전 같은 트랜잭션에서 버전 2의 DB 행을 확인한다.
            Long newSubmissionId = jdbcTemplate.queryForObject("""
                SELECT id
                FROM submissions
                WHERE job_id = ? AND object_key = ? AND version = 2
                """, Long.class, jobId, uploadedKey);

            assertThat(newSubmissionId).isNotNull();
            failedSubmissionId.set(newSubmissionId);

            throw new IllegalStateException("재제출 알림 저장 직후 DB 롤백 검증");
        }).when(notificationSpy).recordOnce(
            eq(adminId),
            anyString(),
            eq(NotificationType.SUBMISSION_COMPLETED),
            eq(target),
            startsWith("고객이 보완 자료를 다시 제출했습니다.")
        );

        try {
            mockMvc.perform(multipartSubmission("guide-v2.pdf", revisedPdf))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));

            String failedKey = failedObjectKey.get();
            Long failedId = failedSubmissionId.get();

            assertThat(failedKey).isNotNull().isNotEqualTo(firstKey);
            assertThat(failedId).isNotNull().isNotEqualTo(firstId);

            assertJob("REVISION_REQUIRED", firstId);

            assertThat(jdbcTemplate.queryForList("""
                SELECT id FROM submissions WHERE job_id = ? ORDER BY version ASC
                """, Long.class, jobId)).containsExactly(firstId);

            assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM test_questions WHERE submission_id = ?
                """, Long.class, failedId)).isZero();

            String failedEventKey = "SUBMISSION_RECEIVED:submission:" + failedId;

            assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM work_events WHERE job_id = ? AND event_key = ?
                """, Long.class, jobId, failedEventKey)).isZero();

            assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM notifications
                WHERE target_type = 'PRODUCTION_JOB'
                  AND target_id = ?
                  AND event_key = ?
                """, Long.class, jobId, failedEventKey)).isZero();

            assertThatThrownBy(() -> {
                try (InputStream stored = fileStorage.load(failedKey)) {
                    stored.readAllBytes();
                }
            })
                .as("롤백된 재제출의 PDF")
                .isInstanceOf(UncheckedIOException.class)
                .hasCauseInstanceOf(NoSuchFileException.class);

            assertDownload(firstId, firstPdf);
        } finally {
            // 실패한 단언 때문에 DB에서 찾을 수 없는 테스트 객체가 남지 않도록 정리한다.
            String failedKey = failedObjectKey.get();
            if (failedKey != null && !failedKey.equals(firstKey)) {
                fileStorage.delete(failedKey);
            }
        }
    }

    private void requestRevision() throws Exception {
        mockMvc.perform(asUser(
                post(REVISION_URL, jobId)
                    .with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                    {"reason": "%s"}
                    """.formatted(REASON)),
                adminId, Role.ADMIN
            ))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.id").value(jobId.toString()))
            .andExpect(jsonPath("$.data.status").value("REVISION_REQUIRED"))
            .andExpect(jsonPath("$.data.assignedAdminId").value(adminId.toString()));
    }

    private Long submit(String fileName, byte[] pdf, int expectedVersion) throws Exception {
        String response = mockMvc.perform(multipartSubmission(fileName, pdf))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.version").value(expectedVersion))
            .andExpect(jsonPath("$.data.fileName").value(fileName))
            .andReturn().getResponse().getContentAsString();

        String submissionId = JsonPath.read(response, "$.data.id");
        return Long.valueOf(submissionId);
    }

    private MockMultipartHttpServletRequestBuilder multipartSubmission(
        String fileName,
        byte[] pdf
    ) {
        MockMultipartHttpServletRequestBuilder request = multipart(SUBMISSIONS_URL, jobId);

        request.file(new MockMultipartFile("file", fileName, "application/pdf", pdf));
        request.file(new MockMultipartFile(
            "metadata", "", "application/json", METADATA.getBytes(StandardCharsets.UTF_8)
        ));
        request.with(csrf());
        request.header("X-Dev-User-Id", customerId.toString());
        request.header("X-Dev-Role", Role.CLIENT.name());
        return request;
    }

    private void assertRevisionRequestStored(Long submissionId) {
        String eventKey = "REVISION_REQUESTED:submission:" + submissionId;

        assertThat(jdbcTemplate.queryForList("""
            SELECT reason
            FROM work_events
            WHERE job_id = ?
              AND actor_id = ?
              AND event_key = ?
              AND type = 'REVISION_REQUESTED'
              AND from_status = 'REVIEWING'
              AND to_status = 'REVISION_REQUIRED'
            """, String.class, jobId, adminId, eventKey)).containsExactly(REASON);

        assertThat(jdbcTemplate.queryForList("""
            SELECT member_id
            FROM notifications
            WHERE target_type = 'PRODUCTION_JOB'
              AND target_id = ?
              AND type = 'REVISION_REQUESTED'
              AND event_key = ?
            """, Long.class, jobId, eventKey)).containsExactly(customerId);
    }

    private void assertJob(String expectedStatus, Long expectedSubmissionId) {
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM production_jobs WHERE id = ?",
            String.class, jobId
        )).isEqualTo(expectedStatus);

        assertThat(jdbcTemplate.queryForObject(
            "SELECT current_submission_id FROM production_jobs WHERE id = ?",
            Long.class, jobId
        )).isEqualTo(expectedSubmissionId);
    }

    private void assertDownload(Long submissionId, byte[] expectedPdf) throws Exception {
        String response = mockMvc.perform(asUser(
                get(FILE_URL, submissionId), customerId, Role.CLIENT
            ))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.url").isNotEmpty())
            .andReturn().getResponse().getContentAsString();

        String issuedUrl = JsonPath.read(response, "$.data.url");

        mockMvc.perform(asUser(get(URI.create(issuedUrl)), customerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PDF))
            .andExpect(content().bytes(expectedPdf));
    }

    private MockHttpServletRequestBuilder asUser(
        MockHttpServletRequestBuilder request,
        Long actorId,
        Role role
    ) {
        return request
            .header("X-Dev-User-Id", actorId.toString())
            .header("X-Dev-Role", role.name());
    }

    private byte[] textPdf(String text) throws IOException {
        try (
            PDDocument document = new PDDocument();
            ByteArrayOutputStream output = new ByteArrayOutputStream()
        ) {
            PDPage page = new PDPage();
            document.addPage(page);

            try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                stream.newLineAtOffset(50, 700);
                stream.showText(text);
                stream.endText();
            }

            document.save(output);
            return output.toByteArray();
        }
    }

    private Long insertMember(Role role) {
        String subject = UUID.randomUUID().toString();

        jdbcTemplate.update("""
            INSERT INTO members (issuer, subject, email, role, status)
            VALUES (?, ?, ?, ?, 'ACTIVE')
            """,
            "https://accounts.google.com", subject, subject + "@example.com", role.name()
        );

        return lastInsertedId();
    }

    private Long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
