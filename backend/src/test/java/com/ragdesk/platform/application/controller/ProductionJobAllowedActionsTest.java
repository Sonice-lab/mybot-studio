package com.ragdesk.platform.application.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.DevLoginFilter;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.support.service.SupportRoomService;
import com.ragdesk.platform.support.service.WorkEventSignalService.WorkEventSignal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Import({
    TestcontainersConfiguration.class,
    ProductionJobAllowedActionsTest.FixedClockConfiguration.class
})
@ActiveProfiles("test")
@Transactional
@RecordApplicationEvents
class ProductionJobAllowedActionsTest {

    private static final String PATH =
        "/api/v1/production-jobs/{jobId}";

    private static final Instant NOW =
        Instant.parse("2026-12-19T03:00:00Z");

    private static final long AMOUNT = 15000L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private SupportRoomService supportRoomService;

    @Autowired
    private ApplicationEvents applicationEvents;

    private long ownerId;
    private long adminId;
    private long otherAdminId;
    private long botId;
    private long roomId;
    private long jobId;
    private long submissionId;

    @BeforeEach
    void setUp() {
        ownerId = insertMember(Role.CLIENT);
        adminId = insertMember(Role.ADMIN);
        otherAdminId = insertMember(Role.ADMIN);

        jdbc.update(
            "INSERT INTO workspaces (member_id) VALUES (?)",
            ownerId
        );
        long workspaceId = lastInsertedId();

        botId = chatbotService.createCandidateBot(workspaceId);
        roomId = supportRoomService.createProductionRoom(
            workspaceId, botId
        );

        jdbc.update("""
            INSERT INTO production_jobs (
                room_id, bot_id, kind, status, open_slot
            )
            VALUES (?, ?, 'INITIAL', 'REVIEWING', 1)
            """, roomId, botId);

        jobId = lastInsertedId();
        submissionId = insertSubmission();

        jdbc.update("""
            UPDATE production_jobs
            SET current_submission_id = ?
            WHERE id = ?
            """, submissionId, jobId);
    }

    @Test
    void 미검토_테스트_질문이_있어도_상세_조회는_성공한다()
        throws Exception {

        insertCustomerQuestions(false);

        mockMvc.perform(detailAs(adminId, Role.ADMIN))
            .andExpect(status().isOk())
            .andExpect(jsonPath(
                "$.data.allowedActions",
                containsInAnyOrder("REQUEST_REVISION")
            ));
    }

    @Test
    void 미배정_작업은_검토_완료_후_견적_등록을_허용한다()
        throws Exception {

        insertValidQuestions();

        applicationEvents.clear();

        mockMvc.perform(detailAs(adminId, Role.ADMIN))
            .andExpect(status().isOk())
            .andExpect(jsonPath(
                "$.data.allowedActions",
                containsInAnyOrder(
                    "REQUEST_REVISION",
                    "REGISTER_QUOTE"
                )
            ));

        Long assignedAdminId = jdbc.queryForObject("""
            SELECT assigned_admin_id
            FROM support_rooms
            WHERE id = ?
            """, Long.class, roomId);

        assertThat(assignedAdminId).isNull();
        assertThat(applicationEvents.stream(WorkEventSignal.class))
            .isEmpty();
    }

    @Test
    void 담당_운영자는_견적_등록이_가능하다() throws Exception {
        insertValidQuestions();
        assignAdmin(adminId);

        mockMvc.perform(detailAs(adminId, Role.ADMIN))
            .andExpect(status().isOk())
            .andExpect(jsonPath(
                "$.data.allowedActions",
                containsInAnyOrder(
                    "REQUEST_REVISION",
                    "REGISTER_QUOTE"
                )
            ));
    }

    @Test
    void 비담당_운영자에게는_업무_조작을_허용하지_않는다()
        throws Exception {

        insertValidQuestions();
        assignAdmin(otherAdminId);

        mockMvc.perform(detailAs(adminId, Role.ADMIN))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.allowedActions").isEmpty());
    }

    @Test
    void 기존_견적이_있는_작업은_견적_등록을_허용하지_않는다()
        throws Exception {

        insertValidQuestions();
        insertQuote("INVALIDATED", NOW.plusSeconds(3600));

        mockMvc.perform(detailAs(adminId, Role.ADMIN))
            .andExpect(status().isOk())
            .andExpect(jsonPath(
                "$.data.allowedActions",
                not(hasItem("REGISTER_QUOTE"))
            ));
    }

    @Test
    void 범위_밖_질문에_기대_페이지가_있으면_견적_등록을_제한한다()
        throws Exception {

        insertValidQuestions();

        jdbc.update("""
            UPDATE test_questions
            SET expected_pages = JSON_ARRAY(1)
            WHERE submission_id = ?
              AND kind = 'OUTSIDE'
            """, submissionId);

        mockMvc.perform(detailAs(adminId, Role.ADMIN))
            .andExpect(status().isOk())
            .andExpect(jsonPath(
                "$.data.allowedActions",
                not(hasItem("REGISTER_QUOTE"))
            ));
    }

    @Test
    void 고객은_유효한_미동의_견적에_동의할_수_있다()
        throws Exception {

        setCurrentQuote("OFFERED", NOW.plusSeconds(3600));

        mockMvc.perform(detailAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath(
                "$.data.allowedActions",
                containsInAnyOrder(
                    "CANCEL_JOB",
                    "AGREE_QUOTE"
                )
            ));
    }

    @Test
    void 고객은_유효한_동의_견적으로_신규_주문을_생성할_수_있다()
        throws Exception {

        setCurrentQuote("AGREED", NOW.plusSeconds(3600));

        mockMvc.perform(detailAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath(
                "$.data.allowedActions",
                containsInAnyOrder(
                    "CANCEL_JOB",
                    "CREATE_PAYMENT_ORDER"
                )
            ));
    }

    @ParameterizedTest
    @ValueSource(strings = {"OFFERED", "AGREED"})
    void 견적_유효기간이_지난_경우_동의와_신규_주문을_제한한다(
        String quoteStatus
    ) throws Exception {

        setCurrentQuote(quoteStatus, NOW.minusSeconds(1));

        mockMvc.perform(detailAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath(
                "$.data.allowedActions",
                containsInAnyOrder("CANCEL_JOB")
            ));
    }

    @ParameterizedTest
    @ValueSource(strings = {"OFFERED", "AGREED"})
    void 견적_만료_시각과_현재_시각이_같으면_만료로_판단한다(
        String quoteStatus
    ) throws Exception {

        setCurrentQuote(quoteStatus, NOW);

        mockMvc.perform(detailAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath(
                "$.data.allowedActions",
                containsInAnyOrder("CANCEL_JOB")
            ));
    }

    @Test
    void 현재_견적이_아닌_과거_견적에는_동의할_수_없다()
        throws Exception {

        insertQuote("OFFERED", NOW.plusSeconds(3600));

        jdbc.update("""
            UPDATE production_jobs
            SET status = 'QUOTED'
            WHERE id = ?
            """, jobId);

        mockMvc.perform(detailAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath(
                "$.data.allowedActions",
                not(hasItem("AGREE_QUOTE"))
            ))
            .andExpect(jsonPath(
                "$.data.allowedActions",
                not(hasItem("CREATE_PAYMENT_ORDER"))
            ));
    }

    @Test
    void 유효한_미승인_주문이_있으면_기존_주문_진행만_허용한다()
        throws Exception {

        long quoteId = setCurrentQuote(
            "AGREED", NOW.plusSeconds(3600)
        );

        long orderId = insertOrder(
            quoteId,
            "CREATED",
            NOW.plusSeconds(1800),
            null,
            1
        );

        mockMvc.perform(detailAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.pendingOrder.id")
                .value(Long.toString(orderId)))
            .andExpect(jsonPath(
                "$.data.allowedActions",
                containsInAnyOrder("CONTINUE_PAYMENT")
            ));
    }

    @Test
    void 견적이_만료되어도_기존_주문이_유효하면_결제를_이어갈_수_있다()
        throws Exception {

        long quoteId = setCurrentQuote(
            "AGREED", NOW.minusSeconds(1)
        );

        insertOrder(
            quoteId,
            "CREATED",
            NOW.plusSeconds(1800),
            null,
            1
        );

        mockMvc.perform(detailAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath(
                "$.data.allowedActions",
                containsInAnyOrder("CONTINUE_PAYMENT")
            ));
    }

    @Test
    void 주문_만료_시각과_현재_시각이_같으면_기존_결제를_허용한다()
        throws Exception {

        long quoteId = setCurrentQuote(
            "AGREED", NOW.plusSeconds(3600)
        );

        insertOrder(
            quoteId,
            "CREATED",
            NOW,
            null,
            1
        );

        mockMvc.perform(detailAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath(
                "$.data.allowedActions",
                containsInAnyOrder("CONTINUE_PAYMENT")
            ));
    }

    @Test
    void 만료된_미승인_주문은_신규_주문_생성을_허용한다()
        throws Exception {

        long quoteId = setCurrentQuote(
            "AGREED", NOW.plusSeconds(3600)
        );

        long orderId = insertOrder(
            quoteId,
            "CREATED",
            NOW.minusSeconds(1),
            null,
            1
        );

        Map<String, Object> before = readOrder(orderId);
        applicationEvents.clear();

        mockMvc.perform(detailAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath(
                "$.data.allowedActions",
                containsInAnyOrder("CREATE_PAYMENT_ORDER")
            ));

        // 상세 조회는 만료된 주문의 상태나 진행 슬롯을 변경하지 않는다.
        assertThat(readOrder(orderId)).isEqualTo(before);
        assertThat(applicationEvents.stream(WorkEventSignal.class))
            .isEmpty();
    }

    @Test
    void 승인_기록이_있는_CREATED_주문은_신규_주문과_재승인을_제한한다()
        throws Exception {

        long quoteId = setCurrentQuote(
            "AGREED", NOW.plusSeconds(3600)
        );

        insertOrder(
            quoteId,
            "CREATED",
            NOW.minusSeconds(1),
            NOW.minusSeconds(1800),
            1
        );

        mockMvc.perform(detailAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.allowedActions").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PENDING", "UNKNOWN"})
    void 견적과_주문이_만료되어도_미확정_결제는_결과_확인이_가능하다(
        String orderStatus
    ) throws Exception {

        long quoteId = setCurrentQuote(
            "AGREED", NOW.minusSeconds(3600)
        );

        long orderId = insertOrder(
            quoteId,
            orderStatus,
            NOW.minusSeconds(1800),
            NOW.minusSeconds(3600),
            1
        );

        mockMvc.perform(detailAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.pendingOrder.id")
                .value(Long.toString(orderId)))
            .andExpect(jsonPath(
                "$.data.allowedActions",
                containsInAnyOrder("CHECK_PAYMENT_RESULT")
            ));
    }

    @Test
    void 이전_견적의_미확정_주문도_결과_확인을_허용한다()
        throws Exception {

        long oldQuoteId = insertQuote(
            "INVALIDATED", NOW.minusSeconds(3600)
        );

        long oldOrderId = insertOrder(
            oldQuoteId,
            "UNKNOWN",
            NOW.minusSeconds(1800),
            NOW.minusSeconds(3600),
            1
        );

        setCurrentQuote("AGREED", NOW.plusSeconds(3600));

        mockMvc.perform(detailAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.pendingOrder.id")
                .value(Long.toString(oldOrderId)))
            .andExpect(jsonPath(
                "$.data.allowedActions",
                containsInAnyOrder("CHECK_PAYMENT_RESULT")
            ));
    }

    @Test
    void 결제_실패_후_견적이_유효하면_신규_주문을_허용한다()
        throws Exception {

        long quoteId = setCurrentQuote(
            "AGREED", NOW.plusSeconds(3600)
        );

        insertOrder(
            quoteId,
            "FAILED",
            NOW.plusSeconds(1800),
            NOW.minusSeconds(60),
            null
        );

        mockMvc.perform(detailAs(ownerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath(
                "$.data.allowedActions",
                containsInAnyOrder(
                    "CANCEL_JOB",
                    "CREATE_PAYMENT_ORDER"
                )
            ));
    }

    private MockHttpServletRequestBuilder detailAs(
        long memberId, Role role
    ) {
        return get(PATH, jobId)
            .header(
                DevLoginFilter.USER_ID_HEADER,
                Long.toString(memberId)
            )
            .header(
                DevLoginFilter.ROLE_HEADER,
                role.name()
            );
    }

    private long insertMember(Role role) {
        String subject = UUID.randomUUID().toString();

        jdbc.update("""
            INSERT INTO members (
                issuer, subject, email, name, phone, role, status
            )
            VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE')
            """, "production-job-actions-test", subject,
            subject + "@example.com",
            "테스트 회원",
            "010-0000-0001",
            role.name());

        return lastInsertedId();
    }

    private long insertSubmission() {
        jdbc.update("""
            INSERT INTO submissions (
                job_id, version, object_key, filename,
                size_bytes, page_count, sha256,
                site_name, contact_text, submitted_by
            )
            VALUES (?, 1, ?, 'test.pdf', 100, 3,
                UNHEX(REPEAT('00', 32)),
                '테스트 사이트', '010-0000-0001', ?)
            """, jobId, UUID.randomUUID().toString(), ownerId);

        return lastInsertedId();
    }

    private void insertCustomerQuestions(boolean reviewed) {
        for (int i = 1; i <= 5; i++) {
            jdbc.update("""
                INSERT INTO test_questions (
                    submission_id, text, author_id, kind,
                    enabled, expected_pages
                )
                VALUES (?, ?, ?, 'CUSTOMER', TRUE, CAST(? AS JSON))
                """, submissionId,
                "고객 질문 " + i,
                ownerId,
                reviewed ? "[1]" : null);
        }
    }

    private void insertValidQuestions() {
        insertCustomerQuestions(true);

        for (int i = 1; i <= 2; i++) {
            jdbc.update("""
                INSERT INTO test_questions (
                    submission_id, text, author_id, kind,
                    enabled, expected_pages
                )
                VALUES (?, ?, ?, 'OUTSIDE', TRUE, NULL)
                """, submissionId,
                "범위 밖 질문 " + i,
                adminId);
        }
    }

    private void assignAdmin(long assigneeId) {
        jdbc.update("""
            UPDATE support_rooms
            SET assigned_admin_id = ?,
                assigned_at = ?
            WHERE id = ?
            """, assigneeId, toLocalDateTime(NOW), roomId);
    }

    private long setCurrentQuote(
        String quoteStatus, Instant expiresAt
    ) {
        long quoteId = insertQuote(quoteStatus, expiresAt);

        jdbc.update("""
            UPDATE production_jobs
            SET current_quote_id = ?,
                status = 'QUOTED'
            WHERE id = ?
            """, quoteId, jobId);

        return quoteId;
    }

    private long insertQuote(
        String quoteStatus, Instant expiresAt
    ) {
        Integer version = jdbc.queryForObject("""
            SELECT COALESCE(MAX(version), 0) + 1
            FROM quotes
            WHERE job_id = ?
            """, Integer.class, jobId);

        boolean agreed = "AGREED".equals(quoteStatus);

        jdbc.update("""
            INSERT INTO quotes (
                job_id, submission_id, version,
                amount, reason, status, expires_at,
                agreed_at, agreed_by, author_id
            )
            VALUES (?, ?, ?, ?, '테스트 견적', ?, ?, ?, ?, ?)
            """, jobId,
            submissionId,
            version,
            AMOUNT,
            quoteStatus,
            toLocalDateTime(expiresAt),
            agreed ? toLocalDateTime(NOW.minusSeconds(7200)) : null,
            agreed ? ownerId : null,
            adminId);

        return lastInsertedId();
    }

    private long insertOrder(
        long quoteId,
        String orderStatus,
        Instant expiresAt,
        Instant approvalCommittedAt,
        Integer pendingSlot
    ) {
        jdbc.update("""
            INSERT INTO payment_orders (
                bot_id, quote_id, kind, amount, currency,
                pg_payment_id, status, expires_at,
                pending_slot, approval_committed_at, product_name
            )
            VALUES (
                ?, ?, 'PRODUCTION', ?, 'KRW', ?, ?, ?, ?, ?, '챗봇 제작'
            )
            """, botId,
            quoteId,
            AMOUNT,
            "pay-" + UUID.randomUUID(),
            orderStatus,
            toLocalDateTime(expiresAt),
            pendingSlot,
            approvalCommittedAt == null
                ? null
                : toLocalDateTime(approvalCommittedAt));

        return lastInsertedId();
    }

    private Map<String, Object> readOrder(long orderId) {
        return jdbc.queryForMap("""
            SELECT status,
                   pending_slot,
                   approval_committed_at,
                   expires_at,
                   updated_at
            FROM payment_orders
            WHERE id = ?
            """, orderId);
    }

    private LocalDateTime toLocalDateTime(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private long lastInsertedId() {
        return jdbc.queryForObject(
            "SELECT LAST_INSERT_ID()", Long.class
        );
    }

    @TestConfiguration
    static class FixedClockConfiguration {

        @Bean
        @Primary
        Clock productionJobAllowedActionsTestClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
