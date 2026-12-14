package com.ragdesk.platform.application.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.support.service.ChatMessageService;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
class ProductionJobCancellationControllerTest {

    private static final String CANCEL_URL =
        "/api/v1/production-jobs/{jobId}/cancel";
    private static final String SUBMISSION_REQUEST_URL =
        "/api/v1/production-jobs/{jobId}/submission-request";
    private static final String REVISION_REQUEST_URL =
        "/api/v1/production-jobs/{jobId}/revision-request";
    private static final String MESSAGES_URL =
        "/api/v1/support-rooms/{roomId}/messages";
    private static final String WORK_EVENTS_URL =
        "/api/v1/support-rooms/{roomId}/work-events";

    private static final String REASON = "제작 일정이 변경되었습니다.";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private ChatMessageService chatMessageService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transaction;
    private Long customerId;
    private Long otherCustomerId;
    private Long adminId;
    private Long workspaceId;
    private Long otherWorkspaceId;
    private Long botId;
    private Long roomId;
    private Long jobId;
    private Long quoteId;
    private Long orderId;
    private Long paymentId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {
            customerId = insertMember(Role.CLIENT);
            otherCustomerId = insertMember(Role.CLIENT);
            adminId = insertMember(Role.ADMIN);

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
                INSERT INTO production_jobs (room_id, bot_id, kind, status, open_slot)
                VALUES (?, ?, 'INITIAL', 'CONSULTING', 1)
                """, roomId, botId);
            jobId = lastInsertedId();
        });
    }

    @AfterEach
    void cleanUp() {
        if (jobId == null) {
            return;
        }

        transaction.executeWithoutResult(status -> {
            jdbcTemplate.update("DELETE FROM work_events WHERE job_id = ?", jobId);

            // 작업이 참조하는 FK를 해제한 뒤 결제·견적·제출본을 삭제한다.
            jdbcTemplate.update("""
                UPDATE production_jobs
                SET current_submission_id = NULL,
                    current_quote_id = NULL,
                    paid_payment_id = NULL
                WHERE id = ?
                """, jobId);

            if (paymentId != null) {
                jdbcTemplate.update("DELETE FROM payments WHERE id = ?", paymentId);
            }
            if (orderId != null) {
                jdbcTemplate.update("DELETE FROM payment_orders WHERE id = ?", orderId);
            }
            if (quoteId != null) {
                jdbcTemplate.update("DELETE FROM quotes WHERE id = ?", quoteId);
            }

            jdbcTemplate.update("DELETE FROM submissions WHERE job_id = ?", jobId);
            jdbcTemplate.update("DELETE FROM production_jobs WHERE id = ?", jobId);
            jdbcTemplate.update("DELETE FROM support_messages WHERE room_id = ?", roomId);
            jdbcTemplate.update("DELETE FROM support_assignments WHERE room_id = ?", roomId);
            jdbcTemplate.update("DELETE FROM support_rooms WHERE id = ?", roomId);
            jdbcTemplate.update("DELETE FROM bots WHERE id = ?", botId);
            jdbcTemplate.update(
                "DELETE FROM workspaces WHERE id IN (?, ?)",
                workspaceId, otherWorkspaceId
            );
            jdbcTemplate.update(
                "DELETE FROM members WHERE id IN (?, ?, ?)",
                customerId, otherCustomerId, adminId
            );
        });
    }

    @Test
    void 취소하면_슬롯과_업무_조작은_종료되고_상담은_유지된다() throws Exception {
        sendMessage(customerId, Role.CLIENT, "취소 전에 보낸 메시지");

        mockMvc.perform(cancelAs(customerId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reason": "%s"}
                    """.formatted(REASON)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.id").value(jobId.toString()))
            .andExpect(jsonPath("$.data.roomId").value(roomId.toString()))
            .andExpect(jsonPath("$.data.status").value("CANCELED"))
            .andExpect(jsonPath("$.data.displayStatus").value("신청 취소"))
            .andExpect(jsonPath("$.data.assignedAdminId").value(adminId.toString()));

        assertJob("CANCELED", null);
        assertThat(countCancellationEvents()).isEqualTo(1L);

        StoredCancellation event = jdbcTemplate.queryForObject("""
            SELECT actor_id, from_status, to_status, reason, event_key
            FROM work_events
            WHERE job_id = ? AND type = 'JOB_CANCELED'
            """, (row, rowNumber) -> new StoredCancellation(
            row.getLong("actor_id"),
            row.getString("from_status"),
            row.getString("to_status"),
            row.getString("reason"),
            row.getString("event_key")
        ), jobId);

        assertThat(event).isEqualTo(new StoredCancellation(
            customerId, "CONSULTING", "CANCELED", REASON, "JOB_CANCELED:job:" + jobId
        ));

        mockMvc.perform(asUser(
                post(SUBMISSION_REQUEST_URL, jobId)
                    .with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{}"),
                adminId, Role.ADMIN
            ))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        mockMvc.perform(asUser(
                post(REVISION_REQUEST_URL, jobId)
                    .with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                    {"reason": "자료를 다시 제출해 주세요."}
                    """),
                adminId, Role.ADMIN
            ))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        mockMvc.perform(cancelAs(customerId))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        assertJob("CANCELED", null);
        assertThat(countCancellationEvents()).isEqualTo(1L);

        sendMessage(customerId, Role.CLIENT, "취소 후 고객 메시지");
        sendMessage(adminId, Role.ADMIN, "취소 후 운영자 답변");

        mockMvc.perform(asUser(
                get(MESSAGES_URL, roomId).param("afterSeq", "0"),
                customerId, Role.CLIENT
            ))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.messages.length()").value(3))
            .andExpect(jsonPath("$.data.messages[0].text").value("취소 전에 보낸 메시지"))
            .andExpect(jsonPath("$.data.messages[1].text").value("취소 후 고객 메시지"))
            .andExpect(jsonPath("$.data.messages[2].text").value("취소 후 운영자 답변"));

        mockMvc.perform(asUser(get(WORK_EVENTS_URL, roomId), customerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].type").value("JOB_CANCELED"))
            .andExpect(jsonPath("$.data.items[0].reason").doesNotHaveJsonPath());

        mockMvc.perform(asUser(get(WORK_EVENTS_URL, roomId), adminId, Role.ADMIN))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].type").value("JOB_CANCELED"))
            .andExpect(jsonPath("$.data.items[0].reason").value(REASON));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PENDING", "UNKNOWN"})
    void 만료된_미확정_주문이_있으면_취소를_차단한다(String orderStatus)
        throws Exception {

        prepareExpiredOrder(orderStatus, 1);

        assertThat(jdbcTemplate.queryForObject("""
            SELECT expires_at < UTC_TIMESTAMP(6)
            FROM payment_orders
            WHERE id = ?
            """, Boolean.class, orderId)).isTrue();

        mockMvc.perform(cancelAs(customerId))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PAYMENT_PENDING"));

        assertJob("QUOTED", 1);
        assertThat(countCancellationEvents()).isZero();
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM payment_orders WHERE id = ?",
            String.class, orderId
        )).isEqualTo(orderStatus);
    }

    @Test
    void 결제_실패가_확정되어_슬롯이_해제된_주문은_취소를_막지_않는다()
        throws Exception {

        prepareExpiredOrder("FAILED", null);

        mockMvc.perform(cancelAs(customerId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("CANCELED"));

        assertJob("CANCELED", null);
        assertThat(countCancellationEvents()).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject("""
            SELECT reason FROM work_events WHERE job_id = ? AND type = 'JOB_CANCELED'
            """, String.class, jobId)).isNull();
    }

    @Test
    void 보완_대기_상태라도_확정된_결제가_연결되어_있으면_취소할_수_없다()
        throws Exception {

        prepareExpiredOrder("PAID", null);

        transaction.executeWithoutResult(status -> {
            jdbcTemplate.update("""
                INSERT INTO payments (order_id, amount, paid_at, status)
                VALUES (?, 10000, UTC_TIMESTAMP(6), 'PAID')
                """, orderId);
            paymentId = lastInsertedId();

            jdbcTemplate.update("UPDATE quotes SET status = 'PAID' WHERE id = ?", quoteId);
            jdbcTemplate.update("""
                UPDATE production_jobs
                SET status = 'REVISION_REQUIRED', paid_payment_id = ?
                WHERE id = ?
                """, paymentId, jobId);
        });

        mockMvc.perform(cancelAs(customerId))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        assertJob("REVISION_REQUIRED", 1);
        assertThat(countCancellationEvents()).isZero();
    }

    @Test
    void 다른_고객이_취소를_요청하면_404를_반환한다() throws Exception {
        mockMvc.perform(cancelAs(otherCustomerId))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

        assertJob("CONSULTING", 1);
        assertThat(countCancellationEvents()).isZero();
    }

    private void prepareExpiredOrder(String orderStatus, Integer pendingSlot) {
        transaction.executeWithoutResult(status -> {
            // 결제 판단 테스트에는 견적 FK에 필요한 제출본 메타데이터만 준비한다.
            jdbcTemplate.update("""
                INSERT INTO submissions (
                    job_id, version, object_key, filename, size_bytes, page_count,
                    sha256, site_name, contact_text, submitted_by
                )
                VALUES (?, 1, ?, 'guide.pdf', 1000, 1, ?, '테스트 상점', '고객센터', ?)
                """, jobId, "submissions/" + UUID.randomUUID() + ".pdf",
                new byte[32], customerId);
            Long submissionId = lastInsertedId();

            jdbcTemplate.update("""
                INSERT INTO quotes (
                    job_id, submission_id, version, amount, reason, status,
                    expires_at, agreed_at, agreed_by, author_id
                )
                VALUES (
                    ?, ?, 1, 10000, '테스트 견적', 'AGREED',
                    DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 1 DAY),
                    UTC_TIMESTAMP(6), ?, ?
                )
                """, jobId, submissionId, customerId, adminId);
            quoteId = lastInsertedId();

            jdbcTemplate.update("""
                UPDATE production_jobs
                SET status = 'QUOTED', current_submission_id = ?, current_quote_id = ?
                WHERE id = ?
                """, submissionId, quoteId, jobId);

            jdbcTemplate.update("""
                INSERT INTO payment_orders (
                    bot_id, quote_id, kind, amount, pg_payment_id, status,
                    expires_at, pending_slot, product_name
                )
                VALUES (
                    ?, ?, 'INITIAL', 10000, ?, ?,
                    DATE_SUB(UTC_TIMESTAMP(6), INTERVAL 1 HOUR), ?, '제작'
                )
                """, botId, quoteId, UUID.randomUUID().toString(),
                orderStatus, pendingSlot);
            orderId = lastInsertedId();
        });
    }

    private MockHttpServletRequestBuilder cancelAs(Long actorId) {
        return asUser(post(CANCEL_URL, jobId).with(csrf()), actorId, Role.CLIENT);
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

    private void sendMessage(Long actorId, Role role, String text) {
        chatMessageService.send(
            roomId, new LoginUser(actorId, role), UUID.randomUUID().toString(), text
        );
    }

    private void assertJob(String expectedStatus, Integer expectedOpenSlot) {
        assertThat(jdbcTemplate.queryForObject(
            "SELECT status FROM production_jobs WHERE id = ?", String.class, jobId
        )).isEqualTo(expectedStatus);

        assertThat(jdbcTemplate.queryForObject(
            "SELECT open_slot FROM production_jobs WHERE id = ?", Integer.class, jobId
        )).isEqualTo(expectedOpenSlot);
    }

    private Long countCancellationEvents() {
        return jdbcTemplate.queryForObject("""
            SELECT COUNT(*) FROM work_events WHERE job_id = ? AND type = 'JOB_CANCELED'
            """, Long.class, jobId);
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

    private Long insertWorkspace(Long memberId) {
        jdbcTemplate.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        return lastInsertedId();
    }

    private Long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private record StoredCancellation(
        long actorId,
        String fromStatus,
        String toStatus,
        String reason,
        String eventKey
    ) {}
}
