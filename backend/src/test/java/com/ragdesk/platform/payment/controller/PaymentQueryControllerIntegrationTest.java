package com.ragdesk.platform.payment.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.payment.ProductionPaymentFixture;
import com.ragdesk.platform.support.service.RoomAssignmentService;
import com.ragdesk.platform.support.service.WorkEventSignalService;
import com.ragdesk.platform.support.service.WorkEventSignalService.WorkEventSignal;
import com.ragdesk.platform.token.TokenTestFixture;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
@RecordApplicationEvents
class PaymentQueryControllerIntegrationTest {

    private static final String LIST = "/api/v1/payments";
    private static final String DETAIL = LIST + "/{paymentId}";
    private static final Instant SAME_CREATED_AT = Instant.parse("2026-12-16T03:00:00Z");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationEvents applicationEvents;

    @MockitoSpyBean
    private RoomAssignmentService roomAssignmentService;

    @MockitoSpyBean
    private WorkEventSignalService workEventSignalService;

    private TokenTestFixture owner;

    @BeforeEach
    void setUp() {
        owner = TokenTestFixture.create(jdbc);
    }

    @Test
    void customerListAndDetailReturnTheSamePaymentView() throws Exception {
        long paymentId = ProductionPaymentFixture.create(jdbc, owner.botId, 15000);
        long orderId = jdbc.queryForObject(
            "SELECT order_id FROM payments WHERE id = ?", Long.class, paymentId);
        jdbc.update("UPDATE payment_orders SET product_name = ? WHERE id = ?",
            "주문 당시 제작 상품명", orderId);

        var other = TokenTestFixture.create(jdbc);
        createTokenPayment(other);

        String listBody = mvc.perform(as(get(LIST), owner.memberId, "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items", hasSize(1)))
            .andExpect(jsonPath("$.data.nextCursor").hasJsonPath())
            .andExpect(jsonPath("$.data.nextCursor").value(nullValue()))
            .andReturn().getResponse().getContentAsString();

        String detailBody = mvc.perform(as(get(DETAIL, paymentId), owner.memberId, "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.id").value(Long.toString(paymentId)))
            .andExpect(jsonPath("$.data.orderId").value(Long.toString(orderId)))
            .andExpect(jsonPath("$.data.botId").value(Long.toString(owner.botId)))
            .andExpect(jsonPath("$.data.kind").value("PRODUCTION"))
            .andExpect(jsonPath("$.data.productName").value("주문 당시 제작 상품명"))
            .andExpect(jsonPath("$.data.amount").value(15000))
            .andExpect(jsonPath("$.data.currency").value("KRW"))
            .andExpect(jsonPath("$.data.paidAt").isString())
            .andExpect(jsonPath("$.data.status").value("PAID"))
            .andExpect(jsonPath("$.data.refundedAmount").value(0))
            .andExpect(jsonPath("$.data.refundEligible").value(true))
            .andExpect(jsonPath("$.data.refundIneligibleReason").hasJsonPath())
            .andExpect(jsonPath("$.data.refundIneligibleReason").value(nullValue()))
            .andExpect(jsonPath("$.data.refundRequestId").hasJsonPath())
            .andExpect(jsonPath("$.data.refundRequestId").value(nullValue()))
            .andReturn().getResponse().getContentAsString();

        Map<String, Object> item = JsonPath.read(listBody, "$.data.items[0]");
        Map<String, Object> detail = JsonPath.read(detailBody, "$.data");
        assertThat(item).isEqualTo(detail);
        assertThat(Instant.parse((String) detail.get("paidAt"))).isNotNull();
    }

    @Test
    void returnsTheSameRefundRejectionReasonInListAndDetail() throws Exception {
        long paymentId = createTokenPayment(owner);

        mvc.perform(as(get(LIST), owner.memberId, "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].id").value(Long.toString(paymentId)))
            .andExpect(jsonPath("$.data.items[0].refundEligible").value(false))
            .andExpect(jsonPath("$.data.items[0].refundIneligibleReason")
                .value("UNSUPPORTED_PAYMENT_KIND"));

        mvc.perform(as(get(DETAIL, paymentId), owner.memberId, "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.refundEligible").value(false))
            .andExpect(jsonPath("$.data.refundIneligibleReason")
                .value("UNSUPPORTED_PAYMENT_KIND"));
    }

    @Test
    void operatorCanReadPaymentsAcrossWorkspaces() throws Exception {
        long operatorId = createOperator();
        long ownerPaymentId = createTokenPayment(owner);
        var other = TokenTestFixture.create(jdbc);
        long otherPaymentId = createTokenPayment(other);

        mvc.perform(as(get(LIST).param("limit", "100"), operatorId, "ADMIN"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[*].id", hasItem(Long.toString(ownerPaymentId))))
            .andExpect(jsonPath("$.data.items[*].id", hasItem(Long.toString(otherPaymentId))));

        mvc.perform(as(get(DETAIL, otherPaymentId), operatorId, "ADMIN"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.id").value(Long.toString(otherPaymentId)));
    }

    @Test
    void customerReceivesTheSameNotFoundErrorForForeignAndMissingPayments() throws Exception {
        var other = TokenTestFixture.create(jdbc);
        long foreignPaymentId = createTokenPayment(other);

        expectNotFound(mvc.perform(as(get(DETAIL, foreignPaymentId), owner.memberId, "CLIENT")));
        expectNotFound(mvc.perform(as(get(DETAIL, Long.MAX_VALUE), owner.memberId, "CLIENT")));
    }

    @Test
    void bothEndpointsRequireAuthentication() throws Exception {
        mvc.perform(get(LIST))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mvc.perform(get(DETAIL, 1))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void returnsAnEmptyListWithAnExplicitNullCursor() throws Exception {
        mvc.perform(as(get(LIST), owner.memberId, "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items", hasSize(0)))
            .andExpect(jsonPath("$.data.nextCursor").hasJsonPath())
            .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
    }

    @Test
    void appliesDefaultAndMaximumLimitsAndContinuesFromTheLastReturnedId() throws Exception {
        List<Long> paymentIds = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            paymentIds.add(createTokenPayment(owner));
        }

        // 같은 생성 시각에서 실제 HTTP 커서가 ID 내림차순으로 다음 페이지를 잇는지 확인한다.
        jdbc.update("""
            UPDATE payments p
            JOIN payment_orders o ON o.id = p.order_id
            SET p.created_at = ?
            WHERE o.bot_id = ?
            """, Timestamp.from(SAME_CREATED_AT), owner.botId);

        String firstBody = mvc.perform(as(get(LIST), owner.memberId, "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items", hasSize(30)))
            .andExpect(jsonPath("$.data.items[0].id").value(paymentIds.get(100).toString()))
            .andExpect(jsonPath("$.data.items[29].id").value(paymentIds.get(71).toString()))
            .andExpect(jsonPath("$.data.nextCursor").isNotEmpty())
            .andReturn().getResponse().getContentAsString();

        String cursor = JsonPath.read(firstBody, "$.data.nextCursor");

        mvc.perform(as(get(LIST).param("cursor", cursor).param("limit", "100"),
                owner.memberId, "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items", hasSize(71)))
            .andExpect(jsonPath("$.data.items[0].id").value(paymentIds.get(70).toString()))
            .andExpect(jsonPath("$.data.items[70].id").value(paymentIds.getFirst().toString()))
            .andExpect(jsonPath("$.data.nextCursor").hasJsonPath())
            .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));

        mvc.perform(as(get(LIST).param("limit", "100"), owner.memberId, "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items", hasSize(100)))
            .andExpect(jsonPath("$.data.nextCursor").isNotEmpty());
    }

    @ParameterizedTest
    @CsvSource({"limit, 0", "limit, 101", "limit, abc", "cursor, %%%"})
    void rejectsInvalidListParameters(String parameter, String value) throws Exception {
        expectValidationFailure(
            mvc.perform(as(get(LIST).param(parameter, value), owner.memberId, "CLIENT")));
    }

    @Test
    void rejectsNonNumericPaymentId() throws Exception {
        expectValidationFailure(
            mvc.perform(as(get(DETAIL, "abc"), owner.memberId, "CLIENT")));
    }

    @ParameterizedTest
    @CsvSource({"CLIENT, false", "CLIENT, true", "ADMIN, false", "ADMIN, true"})
    void readsWithoutChangingAssignmentsPaymentsOrWorkHistory(String role, boolean detail)
        throws Exception {
        long paymentId = ProductionPaymentFixture.create(jdbc, owner.botId, 15000);
        long viewerId = "ADMIN".equals(role) ? createOperator() : owner.memberId;
        var before = readSnapshot(paymentId);
        assertThat(before.room().get("assigned_admin_id")).isNull();

        applicationEvents.clear();
        var request = detail ? get(DETAIL, paymentId) : get(LIST);
        mvc.perform(as(request, viewerId, role))
            .andExpect(status().isOk());

        assertThat(readSnapshot(paymentId)).isEqualTo(before);
        verify(roomAssignmentService, never()).claimForAction(any(), any());
        verify(workEventSignalService, never()).appendWorkEventSignal(any(), any());
        assertThat(applicationEvents.stream(WorkEventSignal.class).toList()).isEmpty();
    }

    private ReadSnapshot readSnapshot(long paymentId) {
        long jobId = jdbc.queryForObject(
            "SELECT id FROM production_jobs WHERE paid_payment_id = ?", Long.class, paymentId);
        long roomId = jdbc.queryForObject(
            "SELECT room_id FROM production_jobs WHERE id = ?", Long.class, jobId);

        return new ReadSnapshot(
            jdbc.queryForMap("""
                SELECT assigned_admin_id, assigned_at, last_admin_action_at
                FROM support_rooms WHERE id = ?
                """, roomId),
            jdbc.queryForList(
                "SELECT * FROM support_assignments WHERE room_id = ? ORDER BY id", roomId),
            jdbc.queryForMap("""
                SELECT status, open_slot, updated_at
                FROM production_jobs WHERE id = ?
                """, jobId),
            jdbc.queryForList(
                "SELECT * FROM work_events WHERE job_id = ? ORDER BY id", jobId),
            jdbc.queryForMap("""
                SELECT p.status AS payment_status, p.refunded_amount, p.updated_at AS payment_updated_at,
                       o.status AS order_status, o.updated_at AS order_updated_at
                FROM payments p
                JOIN payment_orders o ON o.id = p.order_id
                WHERE p.id = ?
                """, paymentId)
        );
    }

    private record ReadSnapshot(
        Map<String, Object> room,
        List<Map<String, Object>> assignments,
        Map<String, Object> job,
        List<Map<String, Object>> workEvents,
        Map<String, Object> payment
    ) {}

    private long createTokenPayment(TokenTestFixture fixture) {
        return fixture.createPayment("payment-http-" + UUID.randomUUID());
    }

    private long createOperator() {
        String subject = "payment-http-admin-" + UUID.randomUUID();
        jdbc.update("""
            INSERT INTO members (issuer, subject, email, role, status)
            VALUES ('test', ?, ?, 'ADMIN', 'ACTIVE')
            """, subject, subject + "@example.com");
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private MockHttpServletRequestBuilder as(
        MockHttpServletRequestBuilder request, long memberId, String role
    ) {
        return request.header("X-Dev-User-Id", Long.toString(memberId))
            .header("X-Dev-Role", role);
    }

    private void expectNotFound(ResultActions result) throws Exception {
        result.andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"))
            .andExpect(jsonPath("$.message").isNotEmpty())
            .andExpect(jsonPath("$.requestId").isNotEmpty());
    }

    private void expectValidationFailure(ResultActions result) throws Exception {
        result.andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.message").isNotEmpty())
            .andExpect(jsonPath("$.requestId").isNotEmpty());
    }
}
