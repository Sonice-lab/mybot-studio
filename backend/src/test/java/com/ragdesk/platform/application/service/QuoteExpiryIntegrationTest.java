package com.ragdesk.platform.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.application.repository.QuoteRepository;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Import({
    TestcontainersConfiguration.class,
    QuoteExpiryIntegrationTest.FixedClockConfiguration.class
})
@ActiveProfiles("test")
@Transactional
class QuoteExpiryIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-14T03:00:00Z");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private QuoteRepository quoteRepository;

    @Autowired
    private QuoteService quoteService;

    @Autowired
    private Clock clock;

    private QuoteExpiryScheduler scheduler;
    private Long adminId;
    private Long customerId;
    private Long botId;
    private Long jobId;
    private Long submissionId;

    @BeforeEach
    void setUp() {
        scheduler = new QuoteExpiryScheduler(quoteRepository, quoteService, clock);

        customerId = insertMember("CLIENT");
        adminId = insertMember("ADMIN");

        jdbcTemplate.update(
            "INSERT INTO workspaces (member_id) VALUES (?)", customerId
        );
        Long workspaceId = lastInsertedId();
        botId = chatbotService.createCandidateBot(workspaceId);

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

        jdbcTemplate.update("""
            UPDATE production_jobs SET current_submission_id = ? WHERE id = ?
            """, submissionId, jobId);
    }

    @Test
    void 만료_직전의_현재_견적과_이미_기한이_지난_과거_견적은_유지한다() {
        Long previousQuoteId = insertQuote(1, "OFFERED", NOW.minusSeconds(60));
        Long currentQuoteId = insertQuote(2, "OFFERED", NOW.plusNanos(1_000));
        setCurrentQuote(currentQuoteId);

        scheduler.expireDueQuotes();
        quoteService.expire(previousQuoteId);
        quoteService.expire(currentQuoteId);

        assertThat(quoteStatus(previousQuoteId)).isEqualTo("OFFERED");
        assertThat(quoteStatus(currentQuoteId)).isEqualTo("OFFERED");
        assertThat(jobStatus()).isEqualTo("QUOTED");
        assertThat(expiryEventCount(currentQuoteId)).isZero();
        assertThat(expiryEventCount(previousQuoteId)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"OFFERED", "AGREED"})
    void 만료_정각에_전이하고_반복_실행에도_이력은_한_건이다(String initialStatus) {
        Long quoteId = insertQuote(1, initialStatus, NOW);
        setCurrentQuote(quoteId);

        scheduler.expireDueQuotes();
        scheduler.expireDueQuotes();
        quoteService.expire(quoteId);
        quoteRepository.flush();

        assertThat(quoteStatus(quoteId)).isEqualTo("EXPIRED");
        assertThat(jobStatus()).isEqualTo("QUOTE_EXPIRED");
        assertThat(expiryEventCount(quoteId)).isEqualTo(1);

        if ("AGREED".equals(initialStatus)) {
            assertThat(jdbcTemplate.queryForObject("""
                SELECT agreed_by FROM quotes WHERE id = ?
                """, Long.class, quoteId)).isEqualTo(customerId);
            assertThat(jdbcTemplate.queryForObject("""
                SELECT agreed_at FROM quotes WHERE id = ?
                """, LocalDateTime.class, quoteId)).isEqualTo(utc(NOW.minusSeconds(60)));
        }
    }

    @Test
    void 미확정_주문은_유효시간이_지나도_만료를_보류하고_실패_확정_후_만료한다() {
        Long quoteId = insertQuote(1, "AGREED", NOW);
        setCurrentQuote(quoteId);

        jdbcTemplate.update("""
            INSERT INTO payment_orders (
                bot_id, quote_id, kind, amount, pg_payment_id,
                status, expires_at, pending_slot, product_name
            )
            VALUES (?, ?, 'INITIAL', 150000, ?, 'UNKNOWN', ?, 1, '제작')
            """, botId, quoteId, UUID.randomUUID().toString(), utc(NOW.minusSeconds(60)));
        Long orderId = lastInsertedId();

        scheduler.expireDueQuotes();
        quoteRepository.flush();

        assertThat(quoteStatus(quoteId)).isEqualTo("AGREED");
        assertThat(jobStatus()).isEqualTo("QUOTED");
        assertThat(expiryEventCount(quoteId)).isZero();
        assertThat(jdbcTemplate.queryForObject("""
            SELECT status FROM payment_orders WHERE id = ?
            """, String.class, orderId)).isEqualTo("UNKNOWN");

        jdbcTemplate.update("""
            UPDATE payment_orders SET status = 'FAILED', pending_slot = NULL WHERE id = ?
            """, orderId);

        scheduler.expireDueQuotes();
        quoteRepository.flush();

        assertThat(quoteStatus(quoteId)).isEqualTo("EXPIRED");
        assertThat(jobStatus()).isEqualTo("QUOTE_EXPIRED");
        assertThat(expiryEventCount(quoteId)).isEqualTo(1);
    }

    private Long insertQuote(int version, String status, Instant expiresAt) {
        boolean agreed = "AGREED".equals(status);
        jdbcTemplate.update("""
            INSERT INTO quotes (
                job_id, submission_id, version, amount, reason, status,
                author_id, expires_at, agreed_by, agreed_at
            )
            VALUES (?, ?, ?, 150000, '테스트 견적', ?, ?, ?, ?, ?)
            """, jobId, submissionId, version, status, adminId, utc(expiresAt),
            agreed ? customerId : null, agreed ? utc(NOW.minusSeconds(60)) : null);
        return lastInsertedId();
    }

    private void setCurrentQuote(Long quoteId) {
        jdbcTemplate.update("""
            UPDATE production_jobs SET current_quote_id = ? WHERE id = ?
            """, quoteId, jobId);
    }

    private String quoteStatus(Long quoteId) {
        return jdbcTemplate.queryForObject(
            "SELECT status FROM quotes WHERE id = ?", String.class, quoteId
        );
    }

    private String jobStatus() {
        return jdbcTemplate.queryForObject(
            "SELECT status FROM production_jobs WHERE id = ?", String.class, jobId
        );
    }

    private long expiryEventCount(Long quoteId) {
        return jdbcTemplate.queryForObject("""
            SELECT COUNT(*) FROM work_events
            WHERE job_id = ? AND type = 'QUOTE_EXPIRED'
              AND from_status = 'QUOTED' AND to_status = 'QUOTE_EXPIRED'
              AND actor_id IS NULL AND event_key = ?
            """, Long.class, jobId, "QUOTE_EXPIRED:quote:" + quoteId);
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

    private LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    @TestConfiguration
    static class FixedClockConfiguration {

        @Bean
        @Primary
        Clock quoteExpiryTestClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
