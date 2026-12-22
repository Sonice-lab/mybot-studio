package com.ragdesk.platform.application.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class QuoteOfferControllerTest {

    private static final String QUOTES_URL =
        "/api/v1/production-jobs/{jobId}/quotes";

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
    private Long submissionId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            customerId = insertMember("CLIENT");
            adminId = insertMember("ADMIN");

            jdbcTemplate.update(
                "INSERT INTO workspaces (member_id) VALUES (?)", customerId
            );
            workspaceId = lastInsertedId();
            botId = chatbotService.createCandidateBot(workspaceId);

            jdbcTemplate.update("""
                INSERT INTO support_rooms (
                    workspace_id, bot_id, type, status, last_activity_at
                )
                VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))
                """, workspaceId, botId);
            roomId = lastInsertedId();

            jdbcTemplate.update("""
                INSERT INTO production_jobs (room_id, bot_id, kind, status, open_slot)
                VALUES (?, ?, 'INITIAL', 'REVIEWING', 1)
                """, roomId, botId);
            jobId = lastInsertedId();

            submissionId = insertSubmission(1);
            jdbcTemplate.update("""
                UPDATE production_jobs SET current_submission_id = ? WHERE id = ?
                """, submissionId, jobId);

            for (int number = 1; number <= 5; number++) {
                jdbcTemplate.update("""
                    INSERT INTO test_questions (
                        submission_id, text, author_id, kind, expected_pages
                    )
                    VALUES (?, ?, ?, 'CUSTOMER', JSON_ARRAY(1))
                    """, submissionId, "고객 질문 " + number, customerId);
            }

            for (int number = 1; number <= 2; number++) {
                jdbcTemplate.update("""
                    INSERT INTO test_questions (submission_id, text, author_id, kind)
                    VALUES (?, ?, ?, 'OUTSIDE')
                    """, submissionId, "범위 밖 질문 " + number, adminId);
            }
        });
    }

    @AfterEach
    void cleanUp() {
        transaction.executeWithoutResult(status -> {
            jdbcTemplate.update("DELETE FROM notifications WHERE member_id = ?", customerId);
            jdbcTemplate.update("DELETE FROM work_events WHERE job_id = ?", jobId);
            jdbcTemplate.update("""
                UPDATE production_jobs
                SET current_quote_id = NULL, current_submission_id = NULL
                WHERE id = ?
                """, jobId);
            jdbcTemplate.update("DELETE FROM quotes WHERE job_id = ?", jobId);
            jdbcTemplate.update("""
                DELETE FROM test_questions
                WHERE submission_id IN (SELECT id FROM submissions WHERE job_id = ?)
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
    void 최초_등록으로_담당자가_지정되고_견적과_카드_이력과_알림이_저장된다()
        throws Exception {

        offer(submissionId, "150000")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.jobId").value(jobId.toString()))
            .andExpect(jsonPath("$.data.submissionId").value(submissionId.toString()))
            .andExpect(jsonPath("$.data.amount").value(150000))
            .andExpect(jsonPath("$.data.currency").value("KRW"))
            .andExpect(jsonPath("$.data.status").value("OFFERED"));

        Long quoteId = jdbcTemplate.queryForObject("""
            SELECT quote.id
            FROM production_jobs job
            JOIN quotes quote ON quote.id = job.current_quote_id
            WHERE job.id = ? AND job.status = 'QUOTED'
              AND quote.status = 'OFFERED' AND quote.version = 1
            """, Long.class, jobId);
        assertThat(quoteId).isNotNull();
        assertThat(assignedAdminId()).isEqualTo(adminId);

        assertThat(count("""
            SELECT COUNT(*) FROM work_events
            WHERE job_id = ? AND type = 'QUOTE_REGISTERED'
              AND from_status = 'REVIEWING' AND to_status = 'QUOTED'
              AND event_key = ?
            """, jobId, "QUOTE_REGISTERED:quote:" + quoteId)).isEqualTo(1);

        assertThat(count("""
            SELECT COUNT(*) FROM notifications
            WHERE member_id = ? AND type = 'QUOTE_OFFERED'
              AND target_type = 'PRODUCTION_JOB' AND target_id = ?
            """, customerId, jobId)).isEqualTo(1);

        offer(submissionId, "150000")
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        assertThat(count("SELECT COUNT(*) FROM quotes WHERE job_id = ?", jobId))
            .isEqualTo(1);
    }

    @Test
    void 이전_제출본으로는_최초_견적을_등록할_수_없다() throws Exception {
        Long latestId = transaction.execute(status -> insertSubmission(2));
        jdbcTemplate.update("""
            UPDATE production_jobs SET current_submission_id = ? WHERE id = ?
            """, latestId, jobId);

        offer(submissionId, "150000")
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        assertNoOffer("REVIEWING");
    }

    @Test
    void 보완_요청_상태에서는_최초_견적을_등록할_수_없다() throws Exception {
        jdbcTemplate.update("""
            UPDATE production_jobs SET status = 'REVISION_REQUIRED' WHERE id = ?
            """, jobId);

        offer(submissionId, "150000")
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        assertNoOffer("REVISION_REQUIRED");
    }

    @Test
    void 소수_금액은_정수로_변환되기_전에_거절된다() throws Exception {
        offer(submissionId, "150000.5")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        assertNoOffer("REVIEWING");
    }

    @Test
    void 필수_질문이_빠지면_견적을_거절하고_담당자_선점을_롤백한다() throws Exception {
        jdbcTemplate.update("""
            UPDATE test_questions
            SET enabled = FALSE
            WHERE submission_id = ? AND text = '고객 질문 5'
            """, submissionId);

        offer(submissionId, "150000")
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        assertNoOffer("REVIEWING");
    }

    private ResultActions offer(Long requestedSubmissionId, String amountJson)
        throws Exception {

        return mockMvc.perform(post(QUOTES_URL, jobId)
            .with(csrf())
            .header("X-Dev-User-Id", adminId.toString())
            .header("X-Dev-Role", "ADMIN")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {
                  "submissionId": "%s",
                  "amount": %s,
                  "reason": "제출 자료 검토 결과에 따른 제작 견적"
                }
                """.formatted(requestedSubmissionId, amountJson)));
    }

    private void assertNoOffer(String expectedJobStatus) {
        assertThat(jdbcTemplate.queryForObject("""
            SELECT status FROM production_jobs WHERE id = ?
            """, String.class, jobId)).isEqualTo(expectedJobStatus);
        assertThat(assignedAdminId()).isNull();
        assertThat(count("SELECT COUNT(*) FROM support_assignments WHERE room_id = ?", roomId))
            .isZero();
        assertThat(count("SELECT COUNT(*) FROM quotes WHERE job_id = ?", jobId)).isZero();
        assertThat(count("""
            SELECT COUNT(*) FROM work_events WHERE job_id = ? AND type = 'QUOTE_REGISTERED'
            """, jobId)).isZero();
        assertThat(count("""
            SELECT COUNT(*) FROM notifications WHERE member_id = ? AND type = 'QUOTE_OFFERED'
            """, customerId)).isZero();
    }

    private Long assignedAdminId() {
        return jdbcTemplate.queryForObject("""
            SELECT assigned_admin_id FROM support_rooms WHERE id = ?
            """, Long.class, roomId);
    }

    private long count(String sql, Object... arguments) {
        return jdbcTemplate.queryForObject(sql, Long.class, arguments);
    }

    private Long insertSubmission(int version) {
        jdbcTemplate.update("""
            INSERT INTO submissions (
                job_id, version, object_key, filename, size_bytes, page_count,
                sha256, site_name, contact_text, submitted_by
            )
            VALUES (?, ?, ?, 'guide.pdf', 1000, 1, ?, '테스트 상점', '고객센터', ?)
            """, jobId, version, "submissions/" + UUID.randomUUID() + ".pdf",
            new byte[32], customerId);
        return lastInsertedId();
    }

    private Long insertMember(String role) {
        String subject = UUID.randomUUID().toString();
        jdbcTemplate.update("""
            INSERT INTO members (issuer, subject, email, role, status)
            VALUES (?, ?, ?, ?, 'ACTIVE')
            """, "https://accounts.google.com", subject, subject + "@example.com", role);
        return lastInsertedId();
    }

    private Long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
