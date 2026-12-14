package com.ragdesk.platform.application.controller;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.support.service.SupportRoomService;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class ProductionJobListControllerTest {

    private static final String URL = "/api/v1/production-jobs";
    private static final LocalDateTime CREATED_AT =
        LocalDateTime.of(2026, 12, 10, 3, 0, 0, 123_456_000);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private SupportRoomService supportRoomService;

    private Customer customer;
    private long adminId;

    @BeforeEach
    void setUp() {
        customer = createCustomer();
        adminId = insertMember("ADMIN");
    }

    @Test
    void 본인_워크스페이스의_작업만_반환하고_미배정은_null로_표시한다() throws Exception {
        Customer other = createCustomer();
        Job ownJob = insertJob(customer, "INITIAL", "CONSULTING", CREATED_AT);
        insertJob(other, "INITIAL", "CONSULTING", CREATED_AT.plusDays(1));

        mockMvc.perform(listAs(customer))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items", hasSize(1)))
            .andExpect(jsonPath("$.data.items[0].id").isString())
            .andExpect(jsonPath("$.data.items[0].id").value(ownJob.idText()))
            .andExpect(jsonPath("$.data.items[0].botId").isString())
            .andExpect(jsonPath("$.data.items[0].botId").value(Long.toString(ownJob.botId())))
            .andExpect(jsonPath("$.data.items[0].roomId").isString())
            .andExpect(jsonPath("$.data.items[0].roomId").value(Long.toString(ownJob.roomId())))
            .andExpect(jsonPath("$.data.items[0].kind").value("INITIAL"))
            .andExpect(jsonPath("$.data.items[0].status").value("CONSULTING"))
            .andExpect(jsonPath("$.data.items[0].displayStatus").value("상담 중"))
            .andExpect(jsonPath("$.data.items[0].assignedAdminId").hasJsonPath())
            .andExpect(jsonPath("$.data.items[0].assignedAdminId").value(nullValue()))
            .andExpect(jsonPath("$.data.items[0].createdAt").isNotEmpty())
            .andExpect(jsonPath("$.data.items[0].updatedAt").isNotEmpty())
            .andExpect(jsonPath("$.data.nextCursor").hasJsonPath())
            .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
    }

    @Test
    void 작업이_없으면_빈_목록과_null_커서를_반환한다() throws Exception {
        mockMvc.perform(listAs(customer))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items").isArray())
            .andExpect(jsonPath("$.data.items").isEmpty())
            .andExpect(jsonPath("$.data.nextCursor").hasJsonPath())
            .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
    }

    @Test
    void 상태와_종류를_각각_또는_함께_필터링한다() throws Exception {
        Job initialConsulting = insertJob(
            customer, "INITIAL", "CONSULTING", CREATED_AT);
        Job initialCompleted = insertJob(
            customer, "INITIAL", "COMPLETED", CREATED_AT.plusSeconds(1));
        Job replacementConsulting = insertJob(
            customer, "REPLACEMENT", "CONSULTING", CREATED_AT.plusSeconds(2));

        mockMvc.perform(listAs(customer).param("status", "CONSULTING"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].id", contains(
                replacementConsulting.idText(), initialConsulting.idText())));

        mockMvc.perform(listAs(customer).param("kind", "INITIAL"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].id", contains(
                initialCompleted.idText(), initialConsulting.idText())));

        mockMvc.perform(listAs(customer)
                .param("status", "CONSULTING")
                .param("kind", "INITIAL"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].id", contains(initialConsulting.idText())));
    }

    @Test
    void 생성_시각과_ID_내림차순으로_연속_페이지를_반환한다() throws Exception {
        Job lowerId = insertJob(customer, "INITIAL", "COMPLETED", CREATED_AT);
        Job higherId = insertJob(customer, "INITIAL", "COMPLETED", CREATED_AT);
        Job older = insertJob(
            customer, "INITIAL", "COMPLETED", CREATED_AT.minusSeconds(1));

        String firstCursor = readNextCursor(
            mockMvc.perform(listAs(customer).param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[*].id", contains(higherId.idText())))
        );

        String secondCursor = readNextCursor(
            mockMvc.perform(listAs(customer)
                    .param("limit", "1")
                    .param("cursor", firstCursor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[*].id", contains(lowerId.idText())))
        );

        mockMvc.perform(listAs(customer)
                .param("limit", "1")
                .param("cursor", secondCursor))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].id", contains(older.idText())))
            .andExpect(jsonPath("$.data.nextCursor").hasJsonPath())
            .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
    }

    @Test
    void 필터나_워크스페이스가_다른_커서와_잘못된_커서는_400을_반환한다()
        throws Exception {
        Customer other = createCustomer();
        insertJob(customer, "INITIAL", "COMPLETED", CREATED_AT);
        insertJob(customer, "INITIAL", "COMPLETED", CREATED_AT.plusSeconds(1));

        String cursor = readNextCursor(
            mockMvc.perform(listAs(customer)
                    .param("kind", "INITIAL")
                    .param("limit", "1"))
                .andExpect(status().isOk())
        );

        mockMvc.perform(listAs(customer)
                .param("kind", "REPLACEMENT")
                .param("cursor", cursor))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(listAs(other)
                .param("kind", "INITIAL")
                .param("cursor", cursor))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(listAs(customer).param("cursor", "!!invalid!!"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void limit을_생략하면_30건을_반환하고_최댓값은_100이다() throws Exception {
        for (int index = 0; index < 31; index++) {
            insertJob(customer, "INITIAL", "COMPLETED", CREATED_AT.plusSeconds(index));
        }

        mockMvc.perform(listAs(customer))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items", hasSize(30)))
            .andExpect(jsonPath("$.data.nextCursor").isNotEmpty());

        mockMvc.perform(listAs(customer).param("limit", "100"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items", hasSize(31)))
            .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));

        mockMvc.perform(listAs(customer).param("limit", "101"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 견적에_동의하면_결제_대기와_배정된_운영자_ID를_반환한다() throws Exception {
        Job job = insertJob(customer, "INITIAL", "QUOTED", CREATED_AT);
        jdbc.update("""
            UPDATE support_rooms
            SET assigned_admin_id = ?, assigned_at = UTC_TIMESTAMP(6)
            WHERE id = ?
            """, adminId, job.roomId());
        insertCurrentQuote(job, "AGREED");

        mockMvc.perform(listAs(customer))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].status").value("QUOTED"))
            .andExpect(jsonPath("$.data.items[0].displayStatus").value("결제 대기"))
            .andExpect(jsonPath("$.data.items[0].assignedAdminId").isString())
            .andExpect(jsonPath("$.data.items[0].assignedAdminId").value(Long.toString(adminId)));
    }

    @Test
    void 결제_확인_대기는_견적_만료보다_우선한다() throws Exception {
        Job job = insertJob(customer, "INITIAL", "QUOTE_EXPIRED", CREATED_AT);
        long quoteId = insertCurrentQuote(job, "EXPIRED");

        expectDisplayStatus("견적 만료");

        jdbc.update("""
            INSERT INTO payment_orders (
                bot_id, quote_id, kind, amount, pg_payment_id, status,
                expires_at, pending_slot, product_name
            )
            VALUES (?, ?, 'INITIAL', 10000, ?, 'UNKNOWN', UTC_TIMESTAMP(6), 1, '제작')
            """, job.botId(), quoteId, UUID.randomUUID().toString());

        mockMvc.perform(listAs(customer))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items", hasSize(1)))
            .andExpect(jsonPath("$.data.items[0].status").value("QUOTE_EXPIRED"))
            .andExpect(jsonPath("$.data.items[0].displayStatus").value("결제 확인 중"));
    }

    @ParameterizedTest
    @CsvSource({
        "false, 견적 만료",
        "true, 결제 확인 중"
    })
    void 견적_유효기간이_지나면_결제_미확정_여부에_따라_목록과_상세를_표시한다(
        boolean paymentPending,
        String expectedDisplay
    ) throws Exception {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        LocalDateTime quotedAt = now.minusDays(8);
        LocalDateTime expiresAt = quotedAt.plusDays(7);
        Job job = insertJob(customer, "INITIAL", "QUOTED", quotedAt.minusDays(1));
        long quoteId = insertCurrentQuote(job, "AGREED");

        // 고객 동의 후 7일의 유효기간이 지났고 상태 전이는 아직 반영되지 않은 작업이다.
        jdbc.update("""
            UPDATE quotes
            SET created_at = ?, agreed_at = ?, expires_at = ?
            WHERE id = ?
            """, quotedAt, quotedAt.plusHours(1), expiresAt, quoteId);

        if (paymentPending) {
            // 유효기간 내 시작한 결제의 결과가 조회 시점에도 미확정인 경우다.
            LocalDateTime orderCreatedAt = expiresAt.minusMinutes(10);
            jdbc.update("""
                INSERT INTO payment_orders (
                    bot_id, quote_id, kind, amount, pg_payment_id, status,
                    created_at, expires_at, pending_slot, product_name
                )
                VALUES (?, ?, 'INITIAL', 10000, ?, 'UNKNOWN', ?, ?, 1, '제작')
                """, job.botId(), quoteId, UUID.randomUUID().toString(),
                orderCreatedAt, orderCreatedAt.plusMinutes(30));
        }

        ResultActions list = mockMvc.perform(listAs(customer))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items", hasSize(1)))
            .andExpect(jsonPath("$.data.items[0].id").value(job.idText()));

        ResultActions detail = mockMvc.perform(get(URL + "/{jobId}", job.id())
                .header("X-Dev-User-Id", Long.toString(customer.memberId()))
                .header("X-Dev-Role", "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.id").value(job.idText()));

        assertAll(
            () -> list.andExpect(jsonPath("$.data.items[0].displayStatus")
                .value(expectedDisplay)),
            () -> detail.andExpect(jsonPath("$.data.displayStatus")
                .value(expectedDisplay))
        );
    }

    @ParameterizedTest
    @CsvSource({
        "REJECTED, false, 환불 검토 필요",
        "FAILED, false, 환불 검토 필요",
        "FAILED, true, 환불 처리 중",
        "UNKNOWN, true, 환불 처리 중"
    })
    void 환불_상태와_자동_등록_여부에_따라_표시를_계산한다(
        String refundStatus,
        boolean autoCreated,
        String expectedDisplay
    ) throws Exception {
        Job job = insertJob(customer, "INITIAL", "REFUNDING", CREATED_AT);

        jdbc.update("""
                INSERT INTO refund_requests (
                    bot_id, job_id, requester_id, kind, status,
                    reason, auto_created, request_key
                )
                VALUES (?, ?, ?, 'INITIAL', ?, '테스트 환불', ?, ?)
                """, job.botId(), job.id(), autoCreated ? null : customer.memberId(),
            refundStatus, autoCreated, UUID.randomUUID().toString());

        expectDisplayStatus(expectedDisplay);
    }

    private MockHttpServletRequestBuilder listAs(Customer viewer) {
        return get(URL)
            .header("X-Dev-User-Id", Long.toString(viewer.memberId()))
            .header("X-Dev-Role", "CLIENT");
    }

    private String readNextCursor(ResultActions response) throws Exception {
        String body = response
            .andExpect(jsonPath("$.data.nextCursor").isNotEmpty())
            .andReturn()
            .getResponse()
            .getContentAsString();

        return JsonPath.read(body, "$.data.nextCursor");
    }

    private void expectDisplayStatus(String expectedDisplay) throws Exception {
        mockMvc.perform(listAs(customer))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items", hasSize(1)))
            .andExpect(jsonPath("$.data.items[0].displayStatus").value(expectedDisplay));
    }

    private Customer createCustomer() {
        long memberId = insertMember("CLIENT");
        jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        return new Customer(memberId, lastInsertedId());
    }

    private long insertMember(String role) {
        String subject = UUID.randomUUID().toString();
        jdbc.update("""
            INSERT INTO members (issuer, subject, email, role, status)
            VALUES (?, ?, ?, ?, 'ACTIVE')
            """, "https://accounts.google.com", subject, subject + "@example.com", role);
        return lastInsertedId();
    }

    private Job insertJob(
        Customer owner,
        String kind,
        String jobStatus,
        LocalDateTime createdAt
    ) {
        long botId = chatbotService.createCandidateBot(owner.workspaceId());
        long roomId = supportRoomService.createProductionRoom(owner.workspaceId(), botId);
        Integer openSlot = "COMPLETED".equals(jobStatus) ? null : 1;

        jdbc.update("""
            INSERT INTO production_jobs (room_id, bot_id, kind, status, open_slot, created_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """, roomId, botId, kind, jobStatus, openSlot, createdAt);
        return new Job(lastInsertedId(), botId, roomId);
    }

    private long insertCurrentQuote(Job job, String quoteStatus) {
        jdbc.update("""
            INSERT INTO submissions (
                job_id, version, object_key, filename, size_bytes,
                page_count, sha256, site_name, contact_text, submitted_by
            )
            VALUES (?, 1, ?, 'guide.pdf', 1000, 1, ?, '테스트 사이트', '테스트 문의처', ?)
            """, job.id(), UUID.randomUUID().toString(), new byte[32], customer.memberId());
        long submissionId = lastInsertedId();

        boolean agreed = "AGREED".equals(quoteStatus);
        LocalDateTime expiresAt = agreed ? CREATED_AT.plusYears(10) : CREATED_AT.minusDays(1);

        jdbc.update("""
                INSERT INTO quotes (
                    job_id, submission_id, version, amount, reason, status,
                    expires_at, agreed_at, agreed_by, author_id
                )
                VALUES (?, ?, 1, 10000, '테스트 견적', ?, ?, ?, ?, ?)
                """, job.id(), submissionId, quoteStatus, expiresAt,
            agreed ? CREATED_AT : null, agreed ? customer.memberId() : null, adminId);
        long quoteId = lastInsertedId();

        jdbc.update("""
            UPDATE production_jobs
            SET current_submission_id = ?, current_quote_id = ?
            WHERE id = ?
            """, submissionId, quoteId, job.id());

        return quoteId;
    }

    private long lastInsertedId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private record Customer(long memberId, long workspaceId) {
    }

    private record Job(long id, long botId, long roomId) {

        String idText() {
            return Long.toString(id);
        }
    }
}
