package com.ragdesk.platform.knowledge.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.Role;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class SubmissionQuestionEditIntegrationTest {

    private static final String URL =
        "/api/v1/submissions/{submissionId}/test-questions";
    private static final String UPDATED_TEXT = "환불을 신청하려면 어떻게 해야 하나요?";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transaction;
    private Long customerId;
    private Long adminId;
    private Long workspaceId;
    private Long botId;
    private Long roomId;
    private Long jobId;
    private SubmissionFixture previous;
    private SubmissionFixture current;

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
                VALUES (?, ?, 'PRODUCTION', 'OPEN', ?, UTC_TIMESTAMP(6))
                """, workspaceId, botId, adminId);
            roomId = lastInsertedId();

            jdbcTemplate.update("""
                INSERT INTO production_jobs (
                    room_id, bot_id, kind, status, open_slot
                )
                VALUES (?, ?, 'INITIAL', 'REVIEWING', 1)
                """, roomId, botId);
            jobId = lastInsertedId();

            previous = insertSubmissionWithQuestions(1, 3);
            current = insertSubmissionWithQuestions(2, 7);

            jdbcTemplate.update("""
                UPDATE production_jobs
                SET current_submission_id = ?
                WHERE id = ?
                """, current.submissionId(), jobId);
        });
    }

    @AfterEach
    void cleanUp() {
        if (jobId == null) {
            return;
        }

        transaction.executeWithoutResult(status -> {
            jdbcTemplate.update("""
                DELETE question
                FROM test_questions question
                JOIN submissions submission ON submission.id = question.submission_id
                WHERE submission.job_id = ?
                """, jobId);

            jdbcTemplate.update("""
                UPDATE production_jobs
                SET current_submission_id = NULL
                WHERE id = ?
                """, jobId);

            jdbcTemplate.update("DELETE FROM submissions WHERE job_id = ?", jobId);
            jdbcTemplate.update("DELETE FROM production_jobs WHERE id = ?", jobId);
            jdbcTemplate.update("DELETE FROM support_assignments WHERE room_id = ?", roomId);
            jdbcTemplate.update("DELETE FROM support_rooms WHERE id = ?", roomId);
            jdbcTemplate.update("DELETE FROM bots WHERE id = ?", botId);
            jdbcTemplate.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
            jdbcTemplate.update("DELETE FROM members WHERE id IN (?, ?)", customerId, adminId);
        });
    }

    @Test
    void 담당_운영자가_현재_제출본의_질문을_수정하면_질문_버전이_1_증가한다()
        throws Exception {

        mockMvc.perform(editRequest(current))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items.length()").value(7))
            .andExpect(jsonPath("$.data.items[*].text", hasItem(UPDATED_TEXT)));

        assertThat(readQuestion(current.questionId()))
            .isEqualTo(new StoredQuestion(UPDATED_TEXT, 2));
        assertThat(readRevision(current.submissionId()))
            .isEqualTo(current.initialRevision() + 1);

        assertUnchanged(previous);
    }

    @Test
    void 과거_제출본은_검토_중인_작업에서도_수정할_수_없다() throws Exception {
        mockMvc.perform(editRequest(previous))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        assertUnchanged(previous);
        assertUnchanged(current);
    }

    @Test
    void TESTING_상태에서는_현재_제출본도_수정할_수_없다() throws Exception {
        jdbcTemplate.update(
            "UPDATE production_jobs SET status = 'TESTING' WHERE id = ?", jobId
        );

        mockMvc.perform(editRequest(current))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        assertUnchanged(current);
        assertUnchanged(previous);
    }

    private MockHttpServletRequestBuilder editRequest(SubmissionFixture submission) {
        return put(URL, submission.submissionId())
            .with(csrf())
            .header("X-Dev-User-Id", adminId.toString())
            .header("X-Dev-Role", Role.ADMIN.name())
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {
                  "questions": [
                    {
                      "id": "%s",
                      "text": "%s",
                      "kind": "CUSTOMER",
                      "expectedPages": [2],
                      "enabled": true
                    }
                  ]
                }
                """.formatted(submission.questionId(), UPDATED_TEXT));
    }

    private SubmissionFixture insertSubmissionWithQuestions(int version, int revision) {
        jdbcTemplate.update("""
            INSERT INTO submissions (
                job_id, version, object_key, filename, size_bytes, page_count,
                sha256, site_name, contact_text, submitted_by, question_revision
            )
            VALUES (?, ?, ?, 'guide.pdf', 1000, 3, ?,
                    '테스트 상점', '고객센터', ?, ?)
            """, jobId, version, "submissions/" + UUID.randomUUID() + ".pdf",
            new byte[32], customerId, revision);

        Long submissionId = lastInsertedId();
        Long firstQuestionId = null;
        String firstQuestionText = "버전 " + version + " 고객 질문 1";

        // 질문 수정 API는 수정 후 활성 질문 전체의 구성을 검증한다.
        for (int i = 1; i <= 5; i++) {
            jdbcTemplate.update("""
                INSERT INTO test_questions (
                    submission_id, text, author_id, kind, enabled, expected_pages
                )
                VALUES (?, ?, ?, 'CUSTOMER', TRUE, JSON_ARRAY(1))
                """, submissionId, "버전 " + version + " 고객 질문 " + i, customerId);

            if (i == 1) {
                firstQuestionId = lastInsertedId();
            }
        }

        for (int i = 1; i <= 2; i++) {
            jdbcTemplate.update("""
                INSERT INTO test_questions (
                    submission_id, text, author_id, kind, enabled
                )
                VALUES (?, ?, ?, 'OUTSIDE', TRUE)
                """, submissionId, "범위 밖 질문 " + i, adminId);
        }

        return new SubmissionFixture(submissionId, firstQuestionId, firstQuestionText, revision);
    }

    private void assertUnchanged(SubmissionFixture submission) {
        assertThat(readQuestion(submission.questionId()))
            .isEqualTo(new StoredQuestion(submission.originalText(), 1));
        assertThat(readRevision(submission.submissionId()))
            .isEqualTo(submission.initialRevision());
    }

    private StoredQuestion readQuestion(Long questionId) {
        return jdbcTemplate.queryForObject("""
            SELECT text,
                   CAST(JSON_UNQUOTE(JSON_EXTRACT(expected_pages, '$[0]')) AS UNSIGNED)
                       AS first_expected_page
            FROM test_questions
            WHERE id = ?
            """, (row, rowNumber) -> new StoredQuestion(
            row.getString("text"),
            row.getInt("first_expected_page")
        ), questionId);
    }

    private Integer readRevision(Long submissionId) {
        return jdbcTemplate.queryForObject("""
            SELECT question_revision FROM submissions WHERE id = ?
            """, Integer.class, submissionId);
    }

    private Long insertMember(Role role) {
        String subject = UUID.randomUUID().toString();

        jdbcTemplate.update("""
            INSERT INTO members (issuer, subject, email, role, status)
            VALUES (?, ?, ?, ?, 'ACTIVE')
            """, "https://accounts.google.com", subject,
            subject + "@example.com", role.name());

        return lastInsertedId();
    }

    private Long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private record SubmissionFixture(
        Long submissionId,
        Long questionId,
        String originalText,
        int initialRevision
    ) {}

    private record StoredQuestion(String text, int firstExpectedPage) {}
}
