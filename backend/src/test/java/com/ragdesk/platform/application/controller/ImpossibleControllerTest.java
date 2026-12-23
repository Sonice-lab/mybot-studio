package com.ragdesk.platform.application.controller;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.payment.ProductionPaymentFixture;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

// 제작 불가 판정·철회 API (#80, API-05-09·10): 경로·권한·요청 검증·응답 모양. 테스트 트랜잭션이 끝나면 롤백됨
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class ImpossibleControllerTest {

    private static final String IMPOSSIBLE_URL = "/api/v1/production-jobs/{jobId}/impossible";
    private static final String WITHDRAWAL_URL = "/api/v1/production-jobs/{jobId}/impossible-withdrawal";

    @Autowired MockMvc mockMvc;
    @Autowired JdbcTemplate jdbc;

    private long jobId;
    private long adminId;
    private long clientId;

    @BeforeEach
    void setUp() {
        TokenTestFixture customer = TokenTestFixture.create(jdbc);
        ProductionPaymentFixture.create(jdbc, customer.botId, 15000);
        jobId = jdbc.queryForObject("SELECT id FROM production_jobs WHERE bot_id = ?", Long.class, customer.botId);
        jdbc.update("UPDATE production_jobs SET status = 'TEST_FAILED' WHERE id = ?", jobId);
        adminId = insertMember("ADMIN");
        clientId = customer.memberId;
    }

    @Test
    void 판정하면_작업_정보와_환불_요청_ID를_돌려준다() throws Exception {
        mockMvc.perform(call(adminId, Role.ADMIN, IMPOSSIBLE_URL, "{\"reason\": \"자료 손상\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.id").value(String.valueOf(jobId)))
            .andExpect(jsonPath("$.data.status").value("IMPOSSIBLE"))
            .andExpect(jsonPath("$.data.displayStatus").value("환불 처리 중"))
            .andExpect(jsonPath("$.data.refundRequestId").isString());
    }

    @Test
    void 판정하면_상담방_업무_이력에_JOB_IMPOSSIBLE이_보인다() throws Exception {
        mockMvc.perform(call(adminId, Role.ADMIN, IMPOSSIBLE_URL, "{\"reason\": \"자료 손상\"}"))
            .andExpect(status().isOk());

        long roomId = jdbc.queryForObject("SELECT room_id FROM production_jobs WHERE id = ?", Long.class, jobId);
        mockMvc.perform(get("/api/v1/support-rooms/{roomId}/work-events", roomId)
                .header("X-Dev-User-Id", String.valueOf(adminId))
                .header("X-Dev-Role", Role.ADMIN.name()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].type").value("JOB_IMPOSSIBLE"));
    }

    @Test
    void 철회하면_판정_전_상태의_작업_정보를_돌려준다() throws Exception {
        mockMvc.perform(call(adminId, Role.ADMIN, IMPOSSIBLE_URL, "{\"reason\": \"자료 손상\"}"))
            .andExpect(status().isOk());

        mockMvc.perform(call(adminId, Role.ADMIN, WITHDRAWAL_URL, "{\"reason\": \"자료를 다시 받음\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("TEST_FAILED"));
    }

    @Test
    void 허용_동작은_상태에_따라_제작_불가_판정과_철회를_번갈아_보여_준다() throws Exception {
        // 결제 후 완료 전: 판정만 가능
        mockMvc.perform(detail(adminId))
            .andExpect(jsonPath("$.data.allowedActions", hasItem("MARK_IMPOSSIBLE")))
            .andExpect(jsonPath("$.data.allowedActions", not(hasItem("WITHDRAW_IMPOSSIBLE"))));

        // 판정 뒤 PG 시작 전: 철회만 가능
        mockMvc.perform(call(adminId, Role.ADMIN, IMPOSSIBLE_URL, "{\"reason\": \"자료 손상\"}"))
            .andExpect(status().isOk());
        mockMvc.perform(detail(adminId))
            .andExpect(jsonPath("$.data.allowedActions", hasItem("WITHDRAW_IMPOSSIBLE")))
            .andExpect(jsonPath("$.data.allowedActions", not(hasItem("MARK_IMPOSSIBLE"))));

        // 환불이 시작되어 작업이 REFUNDING이 되면 둘 다 없음
        jdbc.update("UPDATE production_jobs SET status = 'REFUNDING' WHERE id = ?", jobId);
        mockMvc.perform(detail(adminId))
            .andExpect(jsonPath("$.data.allowedActions", not(hasItem("WITHDRAW_IMPOSSIBLE"))))
            .andExpect(jsonPath("$.data.allowedActions", not(hasItem("MARK_IMPOSSIBLE"))));
    }

    @Test
    void 완료된_작업과_결제_전_작업에는_제작_불가_판정을_보여_주지_않는다() throws Exception {
        jdbc.update("UPDATE production_jobs SET status = 'COMPLETED' WHERE id = ?", jobId);
        mockMvc.perform(detail(adminId))
            .andExpect(jsonPath("$.data.allowedActions", not(hasItem("MARK_IMPOSSIBLE"))));

        jdbc.update("UPDATE production_jobs SET status = 'TEST_FAILED', paid_payment_id = NULL WHERE id = ?", jobId);
        mockMvc.perform(detail(adminId))
            .andExpect(jsonPath("$.data.allowedActions", not(hasItem("MARK_IMPOSSIBLE"))));
    }

    @Test
    void 사유가_비어_있으면_400이다() throws Exception {
        mockMvc.perform(call(adminId, Role.ADMIN, IMPOSSIBLE_URL, "{\"reason\": \"  \"}"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(call(adminId, Role.ADMIN, WITHDRAWAL_URL, "{}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void 고객은_403이다() throws Exception {
        mockMvc.perform(call(clientId, Role.CLIENT, IMPOSSIBLE_URL, "{\"reason\": \"사유\"}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(call(clientId, Role.CLIENT, WITHDRAWAL_URL, "{\"reason\": \"사유\"}"))
            .andExpect(status().isForbidden());
    }

    @Test
    void 판정하지_않은_작업의_철회는_409이다() throws Exception {
        mockMvc.perform(call(adminId, Role.ADMIN, WITHDRAWAL_URL, "{\"reason\": \"사유\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    private MockHttpServletRequestBuilder detail(long actorId) {
        return get("/api/v1/production-jobs/{jobId}", jobId)
            .header("X-Dev-User-Id", String.valueOf(actorId))
            .header("X-Dev-Role", Role.ADMIN.name());
    }

    private MockHttpServletRequestBuilder call(long actorId, Role role, String url, String body) {
        return post(url, jobId)
            .with(csrf())
            .header("X-Dev-User-Id", String.valueOf(actorId))
            .header("X-Dev-Role", role.name())
            .contentType(MediaType.APPLICATION_JSON)
            .content(body);
    }

    private long insertMember(String role) {
        jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
            "https://accounts.google.com", UUID.randomUUID().toString(), role.toLowerCase() + "@example.com", role);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
