package com.ragdesk.platform.application.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class QuoteHistoryControllerTest {

    private static final String QUOTES_URL =
        "/api/v1/production-jobs/{jobId}/quotes";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ChatbotService chatbotService;

    private Long customerId;
    private Long otherCustomerId;
    private Long assignedAdminId;
    private Long otherAdminId;
    private Long roomId;
    private Long jobId;
    private Long submissionId;

    @BeforeEach
    void setUp() {
        customerId = insertMember("CLIENT");
        otherCustomerId = insertMember("CLIENT");
        assignedAdminId = insertMember("ADMIN");
        otherAdminId = insertMember("ADMIN");

        Long workspaceId = insertWorkspace(customerId);
        insertWorkspace(otherCustomerId);
        Long botId = chatbotService.createCandidateBot(workspaceId);

        jdbcTemplate.update("""
            INSERT INTO support_rooms (
                workspace_id, bot_id, type, status, assigned_admin_id, last_activity_at
            )
            VALUES (?, ?, 'PRODUCTION', 'OPEN', ?, NOW(6))
            """, workspaceId, botId, assignedAdminId);
        roomId = lastInsertedId();

        jdbcTemplate.update("""
            INSERT INTO production_jobs (room_id, bot_id, kind, status, open_slot)
            VALUES (?, ?, 'INITIAL', 'REVIEWING', 1)
            """, roomId, botId);
        jobId = lastInsertedId();

        jdbcTemplate.update("""
            INSERT INTO submissions (
                job_id, version, object_key, filename, size_bytes, page_count,
                sha256, site_name, contact_text, submitted_by
            )
            VALUES (?, 1, ?, 'guide.pdf', 1000, 1, ?, '테스트 상점', '고객센터', ?)
            """, jobId, "submissions/" + UUID.randomUUID() + ".pdf",
            new byte[32], customerId);
        submissionId = lastInsertedId();

        jdbcTemplate.update("""
            UPDATE production_jobs SET current_submission_id = ? WHERE id = ?
            """, submissionId, jobId);
    }

    @Test
    void 소유_고객은_이전_견적까지_최신순으로_조회한다() throws Exception {
        Long previousQuoteId = insertQuote(1, 100000L, "INVALIDATED");
        Long currentQuoteId = insertQuote(2, 150000L, "OFFERED");
        setCurrentQuote(currentQuoteId);

        historyAs(jobId, customerId, "CLIENT")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items.length()").value(2))
            .andExpect(jsonPath("$.data.items[0].id").value(currentQuoteId.toString()))
            .andExpect(jsonPath("$.data.items[0].jobId").value(jobId.toString()))
            .andExpect(jsonPath("$.data.items[0].submissionId").value(submissionId.toString()))
            .andExpect(jsonPath("$.data.items[0].amount").value(150000))
            .andExpect(jsonPath("$.data.items[0].currency").value("KRW"))
            .andExpect(jsonPath("$.data.items[0].status").value("OFFERED"))
            .andExpect(jsonPath("$.data.items[1].id").value(previousQuoteId.toString()))
            .andExpect(jsonPath("$.data.items[1].status").value("INVALIDATED"))
            .andExpect(jsonPath("$.data.nextCursor").hasJsonPath())
            .andExpect(jsonPath("$.data.nextCursor").doesNotExist());
    }

    @Test
    void 비담당_운영자는_담당_변경_없이_견적을_조회한다() throws Exception {
        Long quoteId = insertQuote(1, 150000L, "OFFERED");
        setCurrentQuote(quoteId);

        historyAs(jobId, otherAdminId, "ADMIN")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].id").value(quoteId.toString()));

        assertThat(jdbcTemplate.queryForObject("""
            SELECT assigned_admin_id FROM support_rooms WHERE id = ?
            """, Long.class, roomId)).isEqualTo(assignedAdminId);
    }

    @Test
    void 타_고객은_견적_이력을_조회할_수_없다() throws Exception {
        setCurrentQuote(insertQuote(1, 150000L, "OFFERED"));

        historyAs(jobId, otherCustomerId, "CLIENT")
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void 미존재_작업은_404를_반환한다() throws Exception {
        historyAs(Long.MAX_VALUE, customerId, "CLIENT")
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void 발급된_견적이_없으면_빈_목록을_반환한다() throws Exception {
        historyAs(jobId, customerId, "CLIENT")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items").isEmpty())
            .andExpect(jsonPath("$.data.nextCursor").hasJsonPath())
            .andExpect(jsonPath("$.data.nextCursor").doesNotExist());
    }

    private ResultActions historyAs(Long requestedJobId, Long actorId, String role)
        throws Exception {
        return mockMvc.perform(get(QUOTES_URL, requestedJobId)
            .header("X-Dev-User-Id", actorId.toString())
            .header("X-Dev-Role", role));
    }

    private void setCurrentQuote(Long quoteId) {
        jdbcTemplate.update("""
            UPDATE production_jobs SET current_quote_id = ?, status = 'QUOTED'
            WHERE id = ?
            """, quoteId, jobId);
    }

    private Long insertQuote(int version, long amount, String quoteStatus) {
        // 두 견적의 등록 시각을 같게 두어 ID 내림차순까지 검증한다.
        jdbcTemplate.update("""
            INSERT INTO quotes (
                job_id, submission_id, version, amount, reason, status,
                author_id, expires_at, created_at
            )
            VALUES (?, ?, ?, ?, '테스트 견적', ?, ?,
                    DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 7 DAY),
                    '2026-12-01 10:00:00.000000')
            """, jobId, submissionId, version, amount, quoteStatus, assignedAdminId);
        return lastInsertedId();
    }

    private Long insertWorkspace(Long memberId) {
        jdbcTemplate.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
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
