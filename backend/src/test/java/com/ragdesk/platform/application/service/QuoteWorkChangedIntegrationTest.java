package com.ragdesk.platform.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.support.websocket.ChatMessageStompController.RoomEvent;
import com.ragdesk.platform.support.websocket.WorkEventSignalPublisher.WorkChanged;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class QuoteWorkChangedIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private QuoteService quoteService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private Clock clock;

    @MockitoSpyBean
    private SimpMessagingTemplate messagingTemplate;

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
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);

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

            for (int index = 1; index <= 5; index++) {
                jdbcTemplate.update("""
                    INSERT INTO test_questions (
                        submission_id, text, author_id, kind, expected_pages
                    )
                    VALUES (?, ?, ?, 'CUSTOMER', JSON_ARRAY(1))
                    """, submissionId, "고객 질문 " + index, customerId);
            }

            for (int index = 1; index <= 2; index++) {
                jdbcTemplate.update("""
                    INSERT INTO test_questions (submission_id, text, author_id, kind)
                    VALUES (?, ?, ?, 'OUTSIDE')
                    """, submissionId, "범위 밖 질문 " + index, adminId);
            }
        });

        clearInvocations(messagingTemplate);
    }

    @AfterEach
    void cleanUp() {
        if (jobId == null) {
            return;
        }

        transaction.executeWithoutResult(status -> {
            jdbcTemplate.update("DELETE FROM notifications WHERE member_id = ?", customerId);
            jdbcTemplate.update("DELETE FROM work_events WHERE job_id = ?", jobId);
            jdbcTemplate.update("""
                UPDATE production_jobs
                SET current_quote_id = NULL, current_submission_id = NULL
                WHERE id = ?
                """, jobId);
            jdbcTemplate.update("DELETE FROM quotes WHERE job_id = ?", jobId);
            jdbcTemplate.update("DELETE FROM test_questions WHERE submission_id = ?", submissionId);
            jdbcTemplate.update("DELETE FROM submissions WHERE id = ?", submissionId);
            jdbcTemplate.update("DELETE FROM production_jobs WHERE id = ?", jobId);
            jdbcTemplate.update("DELETE FROM support_assignments WHERE room_id = ?", roomId);
            jdbcTemplate.update("DELETE FROM support_rooms WHERE id = ?", roomId);
            jdbcTemplate.update("DELETE FROM bots WHERE id = ?", botId);
            jdbcTemplate.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
            jdbcTemplate.update("DELETE FROM members WHERE id IN (?, ?)", customerId, adminId);
        });
    }

    @Test
    void 등록과_동의와_만료는_각각_커밋_후에만_변경_신호를_보낸다() {
        Long quoteId = transaction.execute(status -> {
            Long savedQuoteId = offerQuote();
            assertWorkChangedCount(0);
            return savedQuoteId;
        });

        assertWorkChangedCount(1);
        assertThat(jobStatus()).isEqualTo("QUOTED");

        transaction.executeWithoutResult(status -> {
            quoteService.agree(new LoginUser(customerId, Role.CLIENT), quoteId);
            assertWorkChangedCount(1);
        });

        assertWorkChangedCount(2);
        assertThat(quoteStatus(quoteId)).isEqualTo("AGREED");

        jdbcTemplate.update("""
            UPDATE quotes SET expires_at = ? WHERE id = ?
            """, LocalDateTime.ofInstant(clock.instant().minusSeconds(1), ZoneOffset.UTC),
            quoteId);

        transaction.executeWithoutResult(status -> {
            quoteService.expire(quoteId);
            assertWorkChangedCount(2);
        });

        assertWorkChangedCount(3);
        assertThat(quoteStatus(quoteId)).isEqualTo("EXPIRED");
        assertThat(jobStatus()).isEqualTo("QUOTE_EXPIRED");

        quoteService.expire(quoteId);
        quoteService.listHistory(new LoginUser(customerId, Role.CLIENT), jobId);
        assertWorkChangedCount(3);
    }

    @Test
    void 등록_롤백_시_변경_신호가_발행되지_않고_등록_변경이_되돌아간다() {
        transaction.executeWithoutResult(status -> {
            offerQuote();
            assertWorkChangedCount(0);
            status.setRollbackOnly();
        });

        assertWorkChangedCount(0);
        assertThat(jobStatus()).isEqualTo("REVIEWING");

        assertThat(jdbcTemplate.queryForObject("""
            SELECT current_quote_id FROM production_jobs WHERE id = ?
            """, Long.class, jobId)).isNull();

        assertThat(jdbcTemplate.queryForObject("""
            SELECT assigned_admin_id FROM support_rooms WHERE id = ?
            """, Long.class, roomId)).isNull();

        assertThat(count(
            "SELECT COUNT(*) FROM support_assignments WHERE room_id = ?", roomId
        )).isZero();

        assertThat(count("SELECT COUNT(*) FROM quotes WHERE job_id = ?", jobId)).isZero();

        assertThat(count("""
            SELECT COUNT(*) FROM work_events WHERE job_id = ? AND type = 'QUOTE_REGISTERED'
            """, jobId)).isZero();

        assertThat(count("""
            SELECT COUNT(*) FROM notifications WHERE member_id = ? AND type = 'QUOTE_OFFERED'
            """, customerId)).isZero();
    }

    private Long offerQuote() {
        return Long.valueOf(quoteService.offer(
            new LoginUser(adminId, Role.ADMIN),
            jobId,
            submissionId,
            150_000L,
            "제출 자료 검토에 따른 제작 견적"
        ).id());
    }

    private void assertWorkChangedCount(int expectedCount) {
        verify(messagingTemplate, times(expectedCount)).convertAndSend(
            eq("/topic/rooms/" + roomId),
            argThat((Object message) ->
                message instanceof RoomEvent<?> event
                    && "WORK_CHANGED".equals(event.type())
                    && roomId.toString().equals(event.roomId())
                    && event.payload() instanceof WorkChanged payload
                    && jobId.toString().equals(payload.jobId()))
        );
    }

    private String jobStatus() {
        return jdbcTemplate.queryForObject(
            "SELECT status FROM production_jobs WHERE id = ?", String.class, jobId
        );
    }

    private String quoteStatus(Long quoteId) {
        return jdbcTemplate.queryForObject(
            "SELECT status FROM quotes WHERE id = ?", String.class, quoteId
        );
    }

    private long count(String sql, Object id) {
        return jdbcTemplate.queryForObject(sql, Long.class, id);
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
