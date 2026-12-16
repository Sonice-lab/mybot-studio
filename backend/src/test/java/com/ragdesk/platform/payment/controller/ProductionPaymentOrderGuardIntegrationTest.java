package com.ragdesk.platform.payment.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.external.payment.FakePaymentGateway;
import com.ragdesk.platform.global.external.payment.PgPayment;
import com.ragdesk.platform.global.external.payment.PgStatus;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import com.ragdesk.platform.payment.repository.PaymentRepository;
import com.ragdesk.platform.token.TokenTestFixture;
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
class ProductionPaymentOrderGuardIntegrationTest {

    private static final String CREATE = "/api/v1/quotes/{quoteId}/payment-orders";
    private static final String CONFIRM = "/api/v1/payment-orders/{orderId}/confirm";
    private static final String CANCEL = "/api/v1/production-jobs/{jobId}/cancel";
    private static final String OFFER = "/api/v1/production-jobs/{jobId}/quotes";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private PaymentOrderRepository orders;

    @Autowired
    private PaymentRepository payments;

    @Autowired
    private FakePaymentGateway gateway;

    private TransactionTemplate transaction;
    private TokenTestFixture customer;
    private Long adminId;
    private Long jobId;
    private Long roomId;
    private Long submissionId;
    private Long quoteId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            customer = TokenTestFixture.create(jdbc);

            String subject = UUID.randomUUID().toString();
            jdbc.update("""
                INSERT INTO members (issuer, subject, email, role, status)
                VALUES ('test', ?, ?, 'ADMIN', 'ACTIVE')
                """, subject, subject + "@example.com");
            adminId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

            jobId = jdbc.queryForObject(
                "SELECT id FROM production_jobs WHERE bot_id = ?", Long.class, customer.botId
            );
            roomId = jdbc.queryForObject(
                "SELECT room_id FROM production_jobs WHERE id = ?", Long.class, jobId
            );
            submissionId = jdbc.queryForObject(
                "SELECT id FROM submissions WHERE job_id = ?", Long.class, jobId
            );

            jdbc.update("""
                INSERT INTO quotes (
                    job_id, submission_id, version, amount, reason, status,
                    expires_at, agreed_at, agreed_by, author_id
                )
                VALUES (?, ?, 1, 15000, '제작 결제 차단 검증', 'AGREED',
                        UTC_TIMESTAMP(6) + INTERVAL 1 DAY, UTC_TIMESTAMP(6), ?, ?)
                """, jobId, submissionId, customer.memberId, adminId);
            quoteId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

            jdbc.update("""
                UPDATE production_jobs
                SET status = 'QUOTED', open_slot = 1,
                    current_quote_id = ?, current_submission_id = ?
                WHERE id = ?
                """, quoteId, submissionId, jobId);
        });
    }

    @AfterEach
    void tearDown() {
        if (customer == null) {
            return;
        }

        transaction.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM work_events WHERE job_id = ?", jobId);
            jdbc.update("DELETE FROM support_assignments WHERE room_id = ?", roomId);
            jdbc.update("""
                UPDATE production_jobs
                SET current_quote_id = NULL, current_submission_id = NULL, paid_payment_id = NULL
                WHERE id = ?
                """, jobId);
            jdbc.update("DELETE FROM payment_orders WHERE quote_id = ?", quoteId);
            jdbc.update("DELETE FROM quotes WHERE job_id = ?", jobId);
            customer.delete();
            if (adminId != null) {
                jdbc.update("DELETE FROM members WHERE id = ?", adminId);
            }
        });
    }

    @Test
    void 만료_시각이_지난_미확정_제작_주문은_신청_취소를_막는다() throws Exception {
        PaymentOrder order = createOrder();
        makeExpiredAndUnknown(order.getId());

        mvc.perform(post(CANCEL, jobId)
                .with(csrf())
                .header("X-Dev-User-Id", Long.toString(customer.memberId))
                .header("X-Dev-Role", "CLIENT")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PAYMENT_PENDING"));

        assertThat(jdbc.queryForObject(
            "SELECT status FROM production_jobs WHERE id = ?", String.class, jobId
        )).isEqualTo("QUOTED");
        assertUnresolved(order.getId());
    }

    @Test
    void 미확정_제작_주문이_있으면_견적_등록_가드가_요청을_거절한다() throws Exception {
        PaymentOrder order = createOrder();
        makeExpiredAndUnknown(order.getId());

        // 견적 등록의 REVIEWING 선행 조건을 충족시켜 PAYMENT_PENDING 분기를 검증한다.
        jdbc.update("UPDATE production_jobs SET status = 'REVIEWING' WHERE id = ?", jobId);

        mvc.perform(post(OFFER, jobId)
                .with(csrf())
                .header("X-Dev-User-Id", adminId.toString())
                .header("X-Dev-Role", "ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"submissionId":"%s","amount":17000,"reason":"견적 등록 차단 검증"}
                    """.formatted(submissionId)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PAYMENT_PENDING"));

        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM quotes WHERE job_id = ?", Long.class, jobId
        )).isEqualTo(1L);
        assertThat(jdbc.queryForObject(
            "SELECT current_quote_id FROM production_jobs WHERE id = ?", Long.class, jobId
        )).isEqualTo(quoteId);
        assertUnresolved(order.getId());
    }

    @Test
    void PG_확정_실패_후_같은_유효_견적으로_새_결제_ID를_발급한다() throws Exception {
        PaymentOrder first = createOrder();
        gateway.setPayment(new PgPayment(
            first.getPgPaymentId(), PgStatus.FAILED, first.getAmount(), first.getCurrency()
        ));

        mvc.perform(post(CONFIRM, first.getId())
                .with(csrf())
                .header("X-Dev-User-Id", Long.toString(customer.memberId))
                .header("X-Dev-Role", "CLIENT")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"paymentToken\":\"test-failure-token\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PAYMENT_APPROVAL_FAILED"));

        PaymentOrder failed = orders.findById(first.getId()).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo("FAILED");
        assertThat(failed.getPendingSlot()).isNull();
        assertThat(payments.findByOrderId(failed.getId())).isEmpty();

        PaymentOrder second = createOrder();

        assertThat(second.getId()).isNotEqualTo(first.getId());
        assertThat(second.getPgPaymentId()).isNotEqualTo(first.getPgPaymentId());
        assertThat(second.getQuoteId()).isEqualTo(quoteId);
        assertThat(second.getAmount()).isEqualTo(first.getAmount());
        assertThat(second.getStatus()).isEqualTo("CREATED");
        assertThat(second.getPendingSlot()).isEqualTo(1);
        assertThat(orders.findById(first.getId()).orElseThrow().getStatus()).isEqualTo("FAILED");
    }

    private PaymentOrder createOrder() throws Exception {
        createRequest().andExpect(status().isCreated());

        Long latestOrderId = jdbc.queryForObject("""
            SELECT id FROM payment_orders WHERE quote_id = ? ORDER BY id DESC LIMIT 1
            """, Long.class, quoteId);
        return orders.findById(latestOrderId).orElseThrow();
    }

    private ResultActions createRequest() throws Exception {
        return mvc.perform(post(CREATE, quoteId)
            .with(csrf())
            .header("X-Dev-User-Id", Long.toString(customer.memberId))
            .header("X-Dev-Role", "CLIENT")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{}"));
    }

    private void makeExpiredAndUnknown(Long orderId) {
        jdbc.update("""
            UPDATE payment_orders
            SET status = 'UNKNOWN',
                approval_committed_at = UTC_TIMESTAMP(6) - INTERVAL 2 MINUTE,
                expires_at = UTC_TIMESTAMP(6) - INTERVAL 1 MINUTE
            WHERE id = ?
            """, orderId);
    }

    private void assertUnresolved(Long orderId) {
        PaymentOrder order = orders.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo("UNKNOWN");
        assertThat(order.getPendingSlot()).isEqualTo(1);
        assertThat(payments.findByOrderId(orderId)).isEmpty();
    }
}
