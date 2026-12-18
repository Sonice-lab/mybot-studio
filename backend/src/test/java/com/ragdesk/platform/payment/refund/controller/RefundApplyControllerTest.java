package com.ragdesk.platform.payment.refund.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManager;
import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.payment.ProductionPaymentFixture;
import com.ragdesk.platform.token.TokenTestFixture;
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

// 고객 환불 신청 (#31, API-07-01)
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class RefundApplyControllerTest {

    private static final String APPLY = "/api/v1/payments/{paymentId}/refund-requests";
    private static final String BODY = "{\"reason\":\"안내한 기능이 동작하지 않습니다\"}";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    private TokenTestFixture customer;
    private long paymentId;

    @BeforeEach
    void setUp() {
        customer = TokenTestFixture.create(jdbc);
        paymentId = ProductionPaymentFixture.create(jdbc, customer.botId, 15000);
    }

    @Test
    void 완료된_최초_제작_결제는_전액_환불_신청이_되고_챗봇이_차단된다() throws Exception {
        applyAs(customer.memberId, "CLIENT", paymentId, BODY)
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.botId").value(Long.toString(customer.botId)))
            .andExpect(jsonPath("$.data.kind").value("INITIAL"))
            .andExpect(jsonPath("$.data.status").value("REQUESTED"))
            .andExpect(jsonPath("$.data.estimatedAmount").value(15000))
            .andExpect(jsonPath("$.data.items[0].paymentId").value(Long.toString(paymentId)))
            .andExpect(jsonPath("$.data.items[0].status").value("READY"))
            .andExpect(jsonPath("$.data.allowedActions[0]").value("CANCEL"));

        assertThat(refundBlock()).isTrue();
        assertThat(requestCount()).isEqualTo(1);
    }

    @Test
    void 남의_결제는_404이고_아무것도_바뀌지_않는다() throws Exception {
        TokenTestFixture other = TokenTestFixture.create(jdbc);

        applyAs(other.memberId, "CLIENT", paymentId, BODY)
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        applyAs(customer.memberId, "CLIENT", Long.MAX_VALUE, BODY)
            .andExpect(status().isNotFound());

        assertThat(refundBlock()).isFalse();
        assertThat(requestCount()).isZero();
    }

    @Test
    void 충전_결제와_완료_전_제작과_이미_환불된_결제는_신청할_수_없다() throws Exception {
        long tokenPaymentId = customer.createPayment("pay-token-" + customer.botId);
        applyAs(customer.memberId, "CLIENT", tokenPaymentId, BODY)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("REFUND_NOT_ELIGIBLE"));

        jdbc.update("UPDATE production_jobs SET status = 'INSPECTION' WHERE bot_id = ?", customer.botId);
        applyAs(customer.memberId, "CLIENT", paymentId, BODY)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("REFUND_NOT_ELIGIBLE"));

        jdbc.update("UPDATE production_jobs SET status = 'COMPLETED' WHERE bot_id = ?", customer.botId);
        jdbc.update("UPDATE payments SET refunded_amount = 1000 WHERE id = ?", paymentId);
        applyAs(customer.memberId, "CLIENT", paymentId, BODY)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("REFUND_NOT_ELIGIBLE"));

        assertThat(refundBlock()).isFalse();
        assertThat(requestCount()).isZero();
    }

    @Test
    void 진행_중인_환불이_있으면_다시_신청할_수_없고_취소_후에는_다시_신청할_수_있다() throws Exception {
        applyAs(customer.memberId, "CLIENT", paymentId, BODY).andExpect(status().isCreated());
        applyAs(customer.memberId, "CLIENT", paymentId, BODY)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("REFUND_NOT_ELIGIBLE"));

        // 취소(반려·철회 포함)된 요청은 진행 중이 아님 → 다시 신청 가능 (BR-REF-03 재검증)
        jdbc.update("UPDATE refund_requests SET status = 'CANCELED' WHERE bot_id = ?", customer.botId);
        applyAs(customer.memberId, "CLIENT", paymentId, BODY).andExpect(status().isCreated());

        assertThat(requestCount()).isEqualTo(2);
    }

    @Test
    void 사유가_없거나_1000자를_넘으면_400이다() throws Exception {
        applyAs(customer.memberId, "CLIENT", paymentId, "{\"reason\":\"  \"}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        applyAs(customer.memberId, "CLIENT", paymentId, "{\"reason\":\"" + "가".repeat(1001) + "\"}")
            .andExpect(status().isBadRequest());

        assertThat(requestCount()).isZero();
    }

    @Test
    void 운영자는_환불을_신청할_수_없다() throws Exception {
        applyAs(customer.memberId, "ADMIN", paymentId, BODY)
            .andExpect(status().isForbidden());

        assertThat(requestCount()).isZero();
    }

    private ResultActions applyAs(long memberId, String role, long targetPaymentId, String body) throws Exception {
        return mvc.perform(post(APPLY, targetPaymentId)
            .with(csrf())
            .header("X-Dev-User-Id", Long.toString(memberId))
            .header("X-Dev-Role", role)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
    }

    // JPA 변경(챗봇 차단)은 커밋 때 DB로 나감 → 롤백되는 테스트에서는 JDBC로 읽기 전에 flush로 먼저 내보냄
    private boolean refundBlock() {
        entityManager.flush();
        return Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT refund_block FROM bots WHERE id = ?", Boolean.class, customer.botId));
    }

    private long requestCount() {
        entityManager.flush();
        Long count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM refund_requests WHERE bot_id = ?", Long.class, customer.botId);
        return count == null ? 0 : count;
    }
}
