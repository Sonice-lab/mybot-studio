package com.ragdesk.platform.token.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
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

// 충전 주문 주소 (#28, API-04-03). 주문 생성 규칙 자체는 #38 테스트가 확인하고, 여기서는 주소·응답·거절 연결만 확인
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class TokenOrderControllerTest {

    private static final String CREATE = "/api/v1/bots/{botId}/token-orders";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private TokenTestFixture customer;

    @BeforeEach
    void setUp() {
        customer = TokenTestFixture.create(jdbc);
    }

    @Test
    void 서버_상품_가격으로_충전_주문을_만든다() throws Exception {
        // 요청에 금액을 넣어도 무시하고 서버 상품 가격을 씀
        createAs(customer.memberId, "CLIENT", customer.botId,
            "{\"productCode\":\"TOKEN_500\",\"amount\":1}")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.botId").value(Long.toString(customer.botId)))
            .andExpect(jsonPath("$.data.kind").value("TOKEN"))
            .andExpect(jsonPath("$.data.quoteId").isEmpty())
            .andExpect(jsonPath("$.data.amount").value(10000))
            .andExpect(jsonPath("$.data.tokenQuantity").value(500))
            .andExpect(jsonPath("$.data.status").value("CREATED"));

        assertThat(orderCount(customer.botId)).isEqualTo(1);
    }

    @Test
    void 남의_챗봇이면_404이고_주문을_만들지_않는다() throws Exception {
        TokenTestFixture other = TokenTestFixture.create(jdbc);

        createAs(other.memberId, "CLIENT", customer.botId, "{\"productCode\":\"TOKEN_500\"}")
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

        assertThat(orderCount(customer.botId)).isZero();
    }

    @Test
    void 없는_상품이나_빈_상품_코드는_400이다() throws Exception {
        createAs(customer.memberId, "CLIENT", customer.botId, "{\"productCode\":\"TOKEN_999\"}")
            .andExpect(status().isBadRequest());
        createAs(customer.memberId, "CLIENT", customer.botId, "{\"productCode\":\"\"}")
            .andExpect(status().isBadRequest());
        createAs(customer.memberId, "CLIENT", customer.botId, "{}")
            .andExpect(status().isBadRequest());

        assertThat(orderCount(customer.botId)).isZero();
    }

    @Test
    void 환불_차단된_챗봇은_409이다() throws Exception {
        jdbc.update("UPDATE bots SET refund_block = TRUE WHERE id = ?", customer.botId);

        createAs(customer.memberId, "CLIENT", customer.botId, "{\"productCode\":\"TOKEN_500\"}")
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("REFUND_BLOCKED"));

        assertThat(orderCount(customer.botId)).isZero();
    }

    @Test
    void 발급_전_챗봇은_409이다() throws Exception {
        jdbc.update("UPDATE bots SET lifecycle = 'PROVISIONING' WHERE id = ?", customer.botId);

        createAs(customer.memberId, "CLIENT", customer.botId, "{\"productCode\":\"TOKEN_500\"}")
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        assertThat(orderCount(customer.botId)).isZero();
    }

    @Test
    void 운영자는_충전_주문을_만들_수_없다() throws Exception {
        createAs(customer.memberId, "ADMIN", customer.botId, "{\"productCode\":\"TOKEN_500\"}")
            .andExpect(status().isForbidden());

        assertThat(orderCount(customer.botId)).isZero();
    }

    private ResultActions createAs(long memberId, String role, long botId, String body) throws Exception {
        return mvc.perform(post(CREATE, botId)
            .with(csrf())
            .header("X-Dev-User-Id", Long.toString(memberId))
            .header("X-Dev-Role", role)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
    }

    private long orderCount(long botId) {
        Long count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM payment_orders WHERE bot_id = ? AND kind = 'TOKEN'", Long.class, botId);
        return count == null ? 0 : count;
    }
}
