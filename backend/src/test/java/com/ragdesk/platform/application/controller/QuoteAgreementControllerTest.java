package com.ragdesk.platform.application.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.application.dto.PayableQuote;
import com.ragdesk.platform.application.error.ApplicationErrorCode;
import com.ragdesk.platform.application.service.QuoteService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@Import({
    TestcontainersConfiguration.class,
    QuoteAgreementControllerTest.FixedClockConfiguration.class
})
@ActiveProfiles("test")
@Transactional
class QuoteAgreementControllerTest {

    private static final String AGREE_URL = "/api/v1/quotes/{quoteId}/agree";
    private static final Instant NOW = Instant.parse("2026-12-14T03:00:00Z");
    private static final long AMOUNT = 150_000L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private QuoteService quoteService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Long customerId;
    private Long otherCustomerId;
    private Long adminId;
    private Long jobId;
    private Long submissionId;
    private Long quoteId;

    @BeforeEach
    void setUp() {
        customerId = insertMember("CLIENT");
        otherCustomerId = insertMember("CLIENT");
        adminId = insertMember("ADMIN");

        Long workspaceId = insertWorkspace(customerId);
        insertWorkspace(otherCustomerId);
        Long botId = chatbotService.createCandidateBot(workspaceId);

        jdbcTemplate.update("""
            INSERT INTO support_rooms (
                workspace_id, bot_id, type, status, assigned_admin_id, last_activity_at
            )
            VALUES (?, ?, 'PRODUCTION', 'OPEN', ?, NOW(6))
            """, workspaceId, botId, adminId);
        Long roomId = lastInsertedId();

        jdbcTemplate.update("""
            INSERT INTO production_jobs (room_id, bot_id, kind, status, open_slot)
            VALUES (?, ?, 'INITIAL', 'QUOTED', 1)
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

        quoteId = insertQuote(1, "OFFERED", NOW.plusSeconds(60));
        jdbcTemplate.update("""
            UPDATE production_jobs
            SET current_submission_id = ?, current_quote_id = ?
            WHERE id = ?
            """, submissionId, quoteId, jobId);
    }

    @Test
    void 최초_동의는_견적에_기록되고_반복_동의에도_이력은_한_건이다() throws Exception {
        agreeAs(quoteId, customerId)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.id").value(quoteId.toString()))
            .andExpect(jsonPath("$.data.status").value("AGREED"))
            .andExpect(jsonPath("$.data.agreedAt").value(NOW.toString()));

        agreeAs(quoteId, customerId)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.agreedAt").value(NOW.toString()));

        assertThat(jdbcTemplate.queryForObject("""
            SELECT agreed_by FROM quotes WHERE id = ?
            """, Long.class, quoteId)).isEqualTo(customerId);

        assertThat(jdbcTemplate.queryForObject("""
            SELECT status FROM production_jobs WHERE id = ?
            """, String.class, jobId)).isEqualTo("QUOTED");

        assertThat(jdbcTemplate.queryForObject("""
            SELECT COUNT(*) FROM work_events
            WHERE job_id = ? AND type = 'QUOTE_AGREED'
              AND actor_id = ? AND event_key = ?
            """, Long.class, jobId, customerId, "QUOTE_AGREED:quote:" + quoteId))
            .isEqualTo(1L);

        assertThat(quoteService.validatePayableQuote(quoteId))
            .isEqualTo(new PayableQuote(quoteId, jobId, AMOUNT, "KRW"));
    }

    @Test
    void 타_고객과_미존재_견적은_동의할_수_없다() throws Exception {
        agreeAs(quoteId, otherCustomerId)
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

        agreeAs(Long.MAX_VALUE, customerId)
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

        assertNoAgreement(quoteId);
    }

    @Test
    void 이전_견적과_무효_견적을_동의나_신규_주문에_사용할_수_없다()
        throws Exception {

        Long previousQuoteId = insertQuote(2, "AGREED", NOW.plusSeconds(60));

        agreeAs(previousQuoteId, customerId)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("QUOTE_INVALIDATED"));
        assertPayableError(previousQuoteId, ApplicationErrorCode.QUOTE_INVALIDATED);

        jdbcTemplate.update("UPDATE quotes SET status = 'INVALIDATED' WHERE id = ?", quoteId);

        agreeAs(quoteId, customerId)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("QUOTE_INVALIDATED"));
        assertPayableError(quoteId, ApplicationErrorCode.QUOTE_INVALIDATED);
    }

    @Test
    void 만료_정각에는_저장_상태가_바뀌기_전에도_동의와_신규_주문을_차단한다()
        throws Exception {

        jdbcTemplate.update("""
            UPDATE quotes SET expires_at = ? WHERE id = ?
            """, LocalDateTime.ofInstant(NOW, ZoneOffset.UTC), quoteId);

        agreeAs(quoteId, customerId)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("QUOTE_EXPIRED"));
        assertNoAgreement(quoteId);

        jdbcTemplate.update("""
            UPDATE quotes
            SET status = 'AGREED', agreed_by = ?, agreed_at = ?
            WHERE id = ?
            """, customerId, LocalDateTime.ofInstant(NOW.minusSeconds(1), ZoneOffset.UTC),
            quoteId);

        assertPayableError(quoteId, ApplicationErrorCode.QUOTE_EXPIRED);
        assertThat(jdbcTemplate.queryForObject("""
            SELECT status FROM quotes WHERE id = ?
            """, String.class, quoteId)).isEqualTo("AGREED");
    }

    @Test
    void 기간_내라도_미동의_견적은_신규_주문에_사용할_수_없다() {
        assertPayableError(quoteId, CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 신규_주문_검증은_호출자_트랜잭션을_요구한다() {
        TransactionTemplate outsideTransaction = new TransactionTemplate(transactionManager);
        outsideTransaction.setPropagationBehavior(
            TransactionDefinition.PROPAGATION_NOT_SUPPORTED
        );

        assertThatThrownBy(() -> outsideTransaction.executeWithoutResult(
            status -> quoteService.validatePayableQuote(quoteId)
        )).isInstanceOf(IllegalTransactionStateException.class);
    }

    private ResultActions agreeAs(Long requestedQuoteId, Long actorId) throws Exception {
        return mockMvc.perform(post(AGREE_URL, requestedQuoteId)
            .with(csrf())
            .header("X-Dev-User-Id", actorId.toString())
            .header("X-Dev-Role", "CLIENT")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{}"));
    }

    private void assertPayableError(
        Long requestedQuoteId,
        com.ragdesk.platform.global.error.ErrorCode expectedCode
    ) {
        assertThatThrownBy(() -> quoteService.validatePayableQuote(requestedQuoteId))
            .isInstanceOfSatisfying(BusinessException.class,
                exception -> assertThat(exception.errorCode()).isEqualTo(expectedCode));
    }

    private void assertNoAgreement(Long requestedQuoteId) {
        assertThat(jdbcTemplate.queryForObject("""
            SELECT status FROM quotes WHERE id = ?
            """, String.class, requestedQuoteId)).isEqualTo("OFFERED");

        assertThat(jdbcTemplate.queryForObject("""
            SELECT COUNT(*) FROM work_events
            WHERE job_id = ? AND type = 'QUOTE_AGREED'
            """, Long.class, jobId)).isZero();
    }

    private Long insertQuote(int version, String quoteStatus, Instant expiresAt) {
        jdbcTemplate.update("""
            INSERT INTO quotes (
                job_id, submission_id, version, amount, reason, status, author_id, expires_at
            )
            VALUES (?, ?, ?, ?, '테스트 견적', ?, ?, ?)
            """, jobId, submissionId, version, AMOUNT, quoteStatus, adminId,
            LocalDateTime.ofInstant(expiresAt, ZoneOffset.UTC));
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

    private Long insertWorkspace(Long memberId) {
        jdbcTemplate.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        return lastInsertedId();
    }

    private Long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    @TestConfiguration
    static class FixedClockConfiguration {

        @Bean
        @Primary
        Clock quoteAgreementTestClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
