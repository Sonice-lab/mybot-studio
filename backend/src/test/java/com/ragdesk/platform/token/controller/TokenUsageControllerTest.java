package com.ragdesk.platform.token.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.token.TokenTestFixture;
import com.ragdesk.platform.token.service.TokenGrantService;
import com.ragdesk.platform.token.service.TokenUsageQueryService;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

// 일별 토큰 사용량 (#71, F-TOK-006). 원장은 시각을 정해 SQL로 넣어 날짜 경계를 확인
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class TokenUsageControllerTest {

    private static final String USAGE = "/api/v1/bots/{botId}/token-usage";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private TokenGrantService grantService;

    private TokenTestFixture customer;
    private LocalDate today;
    private Instant todayStart; // 오늘 KST 자정 (UTC 시각)

    @BeforeEach
    void setUp() {
        customer = TokenTestFixture.create(jdbc);
        today = LocalDate.now(TokenUsageQueryService.KST);
        todayStart = today.atStartOfDay(TokenUsageQueryService.KST).toInstant();
    }

    @Test
    void KST_날짜별로_확정만_세고_사용이_없는_날은_0으로_채운다() throws Exception {
        grantBasic();
        ledger("CONFIRM", todayStart.plus(1, ChronoUnit.MINUTES));   // 오늘 00:01 KST → 오늘
        ledger("CONFIRM", todayStart.plus(2, ChronoUnit.HOURS));     // 오늘
        ledger("CONFIRM", todayStart.minus(1, ChronoUnit.MINUTES));  // 어제 23:59 KST → 어제
        ledger("RESERVE", todayStart.plus(3, ChronoUnit.HOURS));     // 예약은 사용이 아님
        ledger("RETURN", todayStart.plus(4, ChronoUnit.HOURS));      // 반환도 사용이 아님
        ledger("CONFIRM", todayStart.minus(40, ChronoUnit.DAYS));    // 기간 밖

        usage(customer.memberId, customer.botId, "")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.from").value(today.minusDays(29).toString()))
            .andExpect(jsonPath("$.data.to").value(today.toString()))
            .andExpect(jsonPath("$.data.total").value(3))
            .andExpect(jsonPath("$.data.days.length()").value(30))
            .andExpect(jsonPath("$.data.days[29].date").value(today.toString()))
            .andExpect(jsonPath("$.data.days[29].used").value(2))
            .andExpect(jsonPath("$.data.days[28].used").value(1))
            .andExpect(jsonPath("$.data.days[0].used").value(0));
    }

    @Test
    void 기간을_줄일_수_있고_범위를_벗어나면_400이다() throws Exception {
        usage(customer.memberId, customer.botId, "?days=7")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.days.length()").value(7))
            .andExpect(jsonPath("$.data.from").value(today.minusDays(6).toString()));

        usage(customer.memberId, customer.botId, "?days=0").andExpect(status().isBadRequest());
        usage(customer.memberId, customer.botId, "?days=31").andExpect(status().isBadRequest());
    }

    @Test
    void 지갑이_없으면_모두_0이다() throws Exception {
        usage(customer.memberId, customer.botId, "")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.total").value(0))
            .andExpect(jsonPath("$.data.days.length()").value(30));
    }

    @Test
    void 남의_챗봇은_404다() throws Exception {
        TokenTestFixture other = TokenTestFixture.create(jdbc);

        usage(other.memberId, customer.botId, "")
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    private void grantBasic() {
        chatbotService.lockBot(customer.botId); // 테스트 트랜잭션 안이라 그대로 호출 가능
        grantService.grantBasic(customer.botId);
    }

    // 원장 1행을 시각을 정해 직접 넣음 (지갑·묶음은 grantBasic이 만든 것)
    private void ledger(String kind, Instant at) {
        int deltaAvailable = switch (kind) {
            case "RESERVE" -> -1;
            case "RETURN" -> 1;
            default -> 0;
        };
        int deltaReserved = "RESERVE".equals(kind) ? 1 : -1;
        jdbc.update("""
                INSERT INTO token_ledger (created_at, wallet_id, lot_id, kind, delta_available, delta_reserved, event_key)
                SELECT ?, w.id, l.id, ?, ?, ?, ?
                FROM token_wallets w JOIN token_lots l ON l.wallet_id = w.id
                WHERE w.bot_id = ? LIMIT 1
                """,
            LocalDateTime.ofInstant(at, ZoneOffset.UTC), kind, deltaAvailable, deltaReserved,
            "TEST:" + UUID.randomUUID(), customer.botId);
    }

    private ResultActions usage(long memberId, long botId, String query) throws Exception {
        return mvc.perform(get(USAGE + query, botId)
            .header("X-Dev-User-Id", Long.toString(memberId))
            .header("X-Dev-Role", "CLIENT"));
    }
}
