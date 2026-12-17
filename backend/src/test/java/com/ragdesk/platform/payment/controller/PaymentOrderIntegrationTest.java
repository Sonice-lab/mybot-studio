package com.ragdesk.platform.payment.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.service.TokenPaymentOrderService;
import com.ragdesk.platform.token.TokenTestFixture;
import java.util.UUID;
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
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class PaymentOrderIntegrationTest {

    private static final String CREATE = "/api/v1/quotes/{quoteId}/payment-orders";
    private static final String GET = "/api/v1/payment-orders/{orderId}";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TokenPaymentOrderService tokenPaymentOrderService;

    private TokenTestFixture customer;
    private Long quoteId;
    private Long adminId;

    @BeforeEach
    void setUp() {
        customer = TokenTestFixture.create(jdbc);

        String subject = UUID.randomUUID().toString();
        jdbc.update("""
            INSERT INTO members (issuer, subject, email, role, status)
            VALUES ('test', ?, ?, 'ADMIN', 'ACTIVE')
            """, subject, subject + "@example.com");
        adminId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        Long jobId = jdbc.queryForObject(
            "SELECT id FROM production_jobs WHERE bot_id = ?", Long.class, customer.botId
        );
        Long submissionId = jdbc.queryForObject(
            "SELECT id FROM submissions WHERE job_id = ?", Long.class, jobId
        );

        jdbc.update("""
            INSERT INTO quotes (
                job_id, submission_id, version, amount, reason, status,
                expires_at, agreed_at, agreed_by, author_id
            )
            VALUES (?, ?, 1, 15000, '테스트 견적', 'AGREED',
                    UTC_TIMESTAMP(6) + INTERVAL 1 DAY, UTC_TIMESTAMP(6), ?, ?)
            """, jobId, submissionId, customer.memberId, adminId);
        quoteId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        jdbc.update("""
            UPDATE production_jobs
            SET status = 'QUOTED', current_quote_id = ?, current_submission_id = ?
            WHERE id = ?
            """, quoteId, submissionId, jobId);
    }

    @Test
    void 유효한_견적으로_주문을_생성하고_고객과_운영자가_조회한다() throws Exception {
        createAs(customer.memberId, "{}")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.quoteId").value(quoteId.toString()))
            .andExpect(jsonPath("$.data.status").value("CREATED"))
            .andExpect(jsonPath("$.data.amount").value(15000));

        Long orderId = jdbc.queryForObject(
            "SELECT id FROM payment_orders WHERE quote_id = ?", Long.class, quoteId
        );
        Integer lifetime = jdbc.queryForObject("""
            SELECT TIMESTAMPDIFF(SECOND, created_at, expires_at)
            FROM payment_orders WHERE id = ?
            """, Integer.class, orderId);
        assertThat(lifetime).isEqualTo(1800);

        getAs(orderId, customer.memberId, "CLIENT")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.id").value(orderId.toString()));
        getAs(orderId, adminId, "ADMIN").andExpect(status().isOk());

        createAs(customer.memberId, "{}").andExpect(status().isConflict());
    }

    @Test
    void 타_고객과_미존재_주문_조회는_404를_반환한다() throws Exception {
        createAs(customer.memberId, "{}").andExpect(status().isCreated());
        Long orderId = jdbc.queryForObject(
            "SELECT id FROM payment_orders WHERE quote_id = ?", Long.class, quoteId
        );
        TokenTestFixture other = TokenTestFixture.create(jdbc);

        getAs(orderId, other.memberId, "CLIENT").andExpect(status().isNotFound());
        getAs(Long.MAX_VALUE, customer.memberId, "CLIENT").andExpect(status().isNotFound());
    }

    @Test
    void 만료된_견적과_금액을_포함한_생성_요청을_거절한다() throws Exception {
        createAs(customer.memberId, "{\"amount\":1}").andExpect(status().isBadRequest());

        jdbc.update("""
            UPDATE quotes
            SET expires_at = UTC_TIMESTAMP(6) - INTERVAL 1 MINUTE
            WHERE id = ?
            """, quoteId);

        createAs(customer.memberId, "{}").andExpect(status().isConflict());
        Long count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM payment_orders WHERE quote_id = ?", Long.class, quoteId
        );
        assertThat(count).isZero();
    }

    @Test
    void 충전_주문은_서버_상품의_가격과_수량을_저장한다() {
        LoginUser actor = new LoginUser(customer.memberId, Role.CLIENT);

        PaymentOrder order = tokenPaymentOrderService.createOrder(actor, customer.botId, "TOKEN_500");

        assertThat(order.getId()).isNotNull();
        assertThat(order.getKind()).isEqualTo("TOKEN");
        assertThat(order.getQuoteId()).isNull();
        assertThat(order.getAmount()).isEqualTo(10000L);
        assertThat(order.getCurrency()).isEqualTo("KRW");
        assertThat(order.getTokenQuantity()).isEqualTo(500);
        assertThat(order.getStatus()).isEqualTo("CREATED");
        assertThat(order.getPendingSlot()).isEqualTo(1);
    }

    private ResultActions createAs(long memberId, String body) throws Exception {
        return mvc.perform(post(CREATE, quoteId)
            .with(csrf())
            .header("X-Dev-User-Id", Long.toString(memberId))
            .header("X-Dev-Role", "CLIENT")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
    }

    private ResultActions getAs(Long orderId, long memberId, String role) throws Exception {
        return mvc.perform(get(GET, orderId)
            .header("X-Dev-User-Id", Long.toString(memberId))
            .header("X-Dev-Role", role));
    }
}
