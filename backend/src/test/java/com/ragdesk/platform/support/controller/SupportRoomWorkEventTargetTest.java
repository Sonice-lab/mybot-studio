package com.ragdesk.platform.support.controller;

import static org.hamcrest.Matchers.contains;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.entity.WorkEvent;
import com.ragdesk.platform.application.repository.WorkEventRepository;
import com.ragdesk.platform.global.auth.DevLoginFilter;
import com.ragdesk.platform.global.auth.Role;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class SupportRoomWorkEventTargetTest {

    private static final String PATH =
        "/api/v1/support-rooms/{roomId}/work-events";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private WorkEventRepository workEvents;

    private long ownerId;
    private long adminId;
    private long roomId;
    private long jobId;
    private long otherJobId;
    private long botId;
    private long otherBotId;

    @BeforeEach
    void setUp() {
        ownerId = insertMember(Role.CLIENT);
        adminId = insertMember(Role.ADMIN);

        jdbc.update(
            "INSERT INTO workspaces (member_id) VALUES (?)",
            ownerId
        );
        long workspaceId = lastInsertedId();

        botId = insertBot(workspaceId);
        otherBotId = insertBot(workspaceId);

        roomId = insertRoom(workspaceId, botId);
        jobId = insertJob(roomId, botId);

        long otherRoomId = insertRoom(workspaceId, otherBotId);
        otherJobId = insertJob(otherRoomId, otherBotId);
    }

    @Test
    void returnsHistoricalSubmissionAndQuoteIds() throws Exception {
        long oldSubmissionId = insertSubmission(jobId, 1);
        long newSubmissionId = insertSubmission(jobId, 2);

        long oldQuoteId = insertQuote(jobId, oldSubmissionId, 1);
        long newQuoteId = insertQuote(jobId, newSubmissionId, 2);

        insertLegacyEvent(
            "SUBMISSION_RECEIVED",
            "submission",
            oldSubmissionId
        );
        insertLegacyEvent(
            "REVISION_REQUESTED",
            "submission",
            oldSubmissionId
        );
        insertLegacyEvent("QUOTE_REGISTERED", "quote", oldQuoteId);
        insertLegacyEvent("QUOTE_EXPIRED", "quote", oldQuoteId);
        insertLegacyEvent("QUOTE_AGREED", "quote", newQuoteId);

        mockMvc.perform(listAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].quoteId")
                .value(Long.toString(newQuoteId)))
            .andExpect(jsonPath("$.data.items[1].quoteId")
                .value(Long.toString(oldQuoteId)))
            .andExpect(jsonPath("$.data.items[2].quoteId")
                .value(Long.toString(oldQuoteId)))
            .andExpect(jsonPath("$.data.items[3].submissionId")
                .value(Long.toString(oldSubmissionId)))
            .andExpect(jsonPath("$.data.items[4].submissionId")
                .value(Long.toString(oldSubmissionId)))
            .andExpect(jsonPath("$.data.items[0].submissionId")
                .doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.items[0].eventKey")
                .doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.items[0].detail")
                .doesNotHaveJsonPath());
    }

    @Test
    void persistsAndReturnsNewEventTargets() throws Exception {
        long submissionId = insertSubmission(jobId, 1);
        long quoteId = insertQuote(jobId, submissionId, 1);
        long paymentId = insertPayment(quoteId);

        WorkEvent submissionEvent = workEvents.saveAndFlush(
            WorkEvent.submissionReceived(
                jobId,
                ownerId,
                submissionId,
                ProductionJobStatus.SUBMISSION_REQUIRED
            )
        );

        WorkEvent quoteEvent = workEvents.saveAndFlush(
            WorkEvent.quoteRegistered(jobId, adminId, quoteId)
        );

        WorkEvent paymentEvent = workEvents.saveAndFlush(
            WorkEvent.paymentConfirmed(jobId, paymentId)
        );

        mockMvc.perform(listAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath(
                "$.data.items[?(@.type == 'PAYMENT_CONFIRMED')].paymentId",
                contains(Long.toString(paymentId))
            ))
            .andExpect(jsonPath(
                "$.data.items[?(@.type == 'QUOTE_REGISTERED')].quoteId",
                contains(Long.toString(quoteId))
            ))
            .andExpect(jsonPath(
                "$.data.items[?(@.type == 'SUBMISSION_RECEIVED')].submissionId",
                contains(Long.toString(submissionId))
            ));

        assertEquals(
            Long.toString(submissionId),
            readDetail(submissionEvent.getId(), "submissionId")
        );
        assertEquals(
            Long.toString(quoteId),
            readDetail(quoteEvent.getId(), "quoteId")
        );
        assertEquals(
            Long.toString(paymentId),
            readDetail(paymentEvent.getId(), "paymentId")
        );
    }

    @Test
    void returnsLegacyPaymentIdToAdmin() throws Exception {
        long submissionId = insertSubmission(jobId, 1);
        long quoteId = insertQuote(jobId, submissionId, 1);
        long paymentId = insertPayment(quoteId);

        insertLegacyEvent("PAYMENT_CONFIRMED", "payment", paymentId);

        mockMvc.perform(listAs(adminId, Role.ADMIN))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].paymentId")
                .value(Long.toString(paymentId)))
            .andExpect(jsonPath("$.data.items[0].quoteId")
                .doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.items[0].submissionId")
                .doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.items[0].eventKey")
                .doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.items[0].detail")
                .doesNotHaveJsonPath());
    }

    @Test
    void omitsTargetsBelongingToAnotherJob() throws Exception {
        long submissionId = insertSubmission(otherJobId, 1);
        long quoteId = insertQuote(otherJobId, submissionId, 1);
        long paymentId = insertPayment(quoteId);

        insertLegacyEvent(
            "SUBMISSION_RECEIVED", "submission", submissionId
        );
        insertLegacyEvent("QUOTE_REGISTERED", "quote", quoteId);
        insertLegacyEvent("PAYMENT_CONFIRMED", "payment", paymentId);

        mockMvc.perform(listAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].paymentId")
                .doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.items[1].quoteId")
                .doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.items[2].submissionId")
                .doesNotHaveJsonPath());
    }

    @Test
    void omitsSubmissionIdForInitialSubmissionRequest() throws Exception {
        insertLegacyEvent("SUBMISSION_REQUESTED", "job", jobId);

        mockMvc.perform(listAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].type")
                .value("SUBMISSION_REQUESTED"))
            .andExpect(jsonPath("$.data.items[0].submissionId")
                .doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.items[0].quoteId")
                .doesNotHaveJsonPath())
            .andExpect(jsonPath("$.data.items[0].paymentId")
                .doesNotHaveJsonPath());
    }

    @Test
    void omitsTargetWhenDetailAndEventKeyDisagree() throws Exception {
        long submissionId = insertSubmission(jobId, 1);
        long quoteId = insertQuote(jobId, submissionId, 1);
        long otherQuoteId = insertQuote(jobId, submissionId, 2);

        jdbc.update("""
            INSERT INTO work_events (job_id, type, event_key, detail)
            VALUES (?, 'QUOTE_REGISTERED', ?, JSON_OBJECT('quoteId', ?))
            """, jobId, "QUOTE_REGISTERED:quote:" + quoteId,
            Long.toString(otherQuoteId));

        mockMvc.perform(listAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].quoteId")
                .doesNotHaveJsonPath());
    }

    private MockHttpServletRequestBuilder listAs(long memberId, Role role) {
        return get(PATH, roomId)
            .header(DevLoginFilter.USER_ID_HEADER, Long.toString(memberId))
            .header(DevLoginFilter.ROLE_HEADER, role.name());
    }

    private long insertMember(Role role) {
        String subject = UUID.randomUUID().toString();

        jdbc.update("""
            INSERT INTO members (
                issuer, subject, email, name, phone, role, status
            )
            VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE')
            """, "work-event-target-test", subject,
            subject + "@example.com", "테스트 회원",
            "010-0000-0001", role.name());

        return lastInsertedId();
    }

    private long insertBot(long workspaceId) {
        jdbc.update("""
            INSERT INTO bots (workspace_id, public_id, lifecycle)
            VALUES (?, ?, 'DRAFT')
            """, workspaceId, UUID.randomUUID().toString());

        return lastInsertedId();
    }

    private long insertRoom(long workspaceId, long targetBotId) {
        jdbc.update("""
            INSERT INTO support_rooms (
                workspace_id, bot_id, type, status, last_activity_at
            )
            VALUES (?, ?, 'PRODUCTION', 'OPEN', UTC_TIMESTAMP(6))
            """, workspaceId, targetBotId);

        return lastInsertedId();
    }

    private long insertJob(long targetRoomId, long targetBotId) {
        jdbc.update("""
            INSERT INTO production_jobs (
                room_id, bot_id, kind, status
            )
            VALUES (?, ?, 'NEW', 'REVIEWING')
            """, targetRoomId, targetBotId);

        return lastInsertedId();
    }

    private long insertSubmission(long targetJobId, int version) {
        jdbc.update("""
            INSERT INTO submissions (
                job_id, version, object_key, filename,
                size_bytes, page_count, sha256,
                site_name, contact_text, submitted_by
            )
            VALUES (?, ?, ?, 'test.pdf', 100, 1,
                UNHEX(REPEAT('00', 32)), '테스트 사이트', '010-0000-0001', ?)
            """, targetJobId, version, UUID.randomUUID().toString(), ownerId);

        return lastInsertedId();
    }

    private long insertQuote(
        long targetJobId, long submissionId, int version
    ) {
        jdbc.update("""
            INSERT INTO quotes (
                job_id, submission_id, version, amount, reason,
                status, expires_at, author_id
            )
            VALUES (?, ?, ?, 10000, '테스트 견적',
                'ISSUED', DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 7 DAY), ?)
            """, targetJobId, submissionId, version, adminId);

        return lastInsertedId();
    }

    private long insertPayment(long quoteId) {
        Long targetBotId = jdbc.queryForObject("""
            SELECT job.bot_id
            FROM quotes quote
            JOIN production_jobs job ON job.id = quote.job_id
            WHERE quote.id = ?
            """, Long.class, quoteId);

        jdbc.update("""
            INSERT INTO payment_orders (
                bot_id, quote_id, kind, amount,
                pg_payment_id, status, expires_at, product_name
            )
            VALUES (?, ?, 'PRODUCTION', 10000, ?, 'PAID',
                DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 30 MINUTE), '제작 결제')
            """, targetBotId, quoteId, UUID.randomUUID().toString());

        long orderId = lastInsertedId();

        jdbc.update("""
            INSERT INTO payments (order_id, amount, paid_at, status)
            VALUES (?, 10000, UTC_TIMESTAMP(6), 'PAID')
            """, orderId);

        return lastInsertedId();
    }

    private void insertLegacyEvent(
        String type, String targetType, long targetId
    ) {
        jdbc.update("""
            INSERT INTO work_events (
                job_id, type, event_key, created_at
            )
            VALUES (?, ?, ?, '2026-12-08 03:30:00.000000')
            """, jobId, type, type + ":" + targetType + ":" + targetId);
    }

    private String readDetail(long eventId, String field) {
        return jdbc.queryForObject("""
            SELECT JSON_UNQUOTE(JSON_EXTRACT(detail, ?))
            FROM work_events
            WHERE id = ?
            """, String.class, "$." + field, eventId);
    }

    private long lastInsertedId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
