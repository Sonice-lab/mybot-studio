package com.ragdesk.platform.token.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.config.SecurityConfig;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.token.dto.LedgerView;
import com.ragdesk.platform.token.dto.WalletView;
import com.ragdesk.platform.token.entity.TokenLedgerKind;
import com.ragdesk.platform.token.service.TokenUsageQueryService;
import com.ragdesk.platform.token.service.TokenWalletQueryService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

// 웹 계층만 확인 (로그인·소유권 순서·응답 모양). 계산·커서는 TokenWalletQueryServiceTest
@WebMvcTest(TokenWalletController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class TokenWalletControllerTest {

    private static final long WORKSPACE_ID = 10L;
    private static final long BOT_ID = 7L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AccountService accountService;

    @MockitoBean
    private ChatbotService chatbotService;

    @MockitoBean
    private TokenWalletQueryService queryService;

    @MockitoBean
    private TokenUsageQueryService usageService;


    @BeforeEach
    void setUp() {
        given(accountService.requireWorkspace(any())).willReturn(WORKSPACE_ID);
    }

    @Test
    void walletChecksOwnerThenReturnsView() throws Exception {
        given(queryService.getWallet(BOT_ID)).willReturn(new WalletView(149, 1, 0, 99, 50));

        mockMvc.perform(asClient(get("/api/v1/bots/7/wallet")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.available").value(149))
            .andExpect(jsonPath("$.data.reserved").value(1))
            .andExpect(jsonPath("$.data.basicAvailable").value(99))
            .andExpect(jsonPath("$.data.paidAvailable").value(50));

        InOrder order = inOrder(chatbotService, queryService);
        order.verify(chatbotService).requireOwnedBot(BOT_ID, WORKSPACE_ID);
        order.verify(queryService).getWallet(BOT_ID);
    }

    @Test
    void otherCustomersBotIs404AndNothingIsRead() throws Exception {
        willThrow(new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND))
            .given(chatbotService).requireOwnedBot(BOT_ID, WORKSPACE_ID);

        mockMvc.perform(asClient(get("/api/v1/bots/7/wallet")))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        // 이상한 커서를 붙여도 400이 아니라 404 (존재 여부를 드러내지 않음)
        mockMvc.perform(asClient(get("/api/v1/bots/7/token-ledger").param("cursor", "!!bad!!")))
            .andExpect(status().isNotFound());

        verifyNoInteractions(queryService);
    }

    @Test
    void ledgerPassesCursorAndReturnsPage() throws Exception {
        LedgerView item = new LedgerView("31", TokenLedgerKind.CONFIRM, 1, "5", Instant.parse("2026-12-09T03:00:00Z"));
        given(queryService.getLedger(BOT_ID, "abc")).willReturn(new CursorPage<>(List.of(item), "next"));

        mockMvc.perform(asClient(get("/api/v1/bots/7/token-ledger").param("cursor", "abc")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].id").value("31"))
            .andExpect(jsonPath("$.data.items[0].type").value("CONFIRM"))
            .andExpect(jsonPath("$.data.items[0].quantity").value(1))
            .andExpect(jsonPath("$.data.nextCursor").value("next"));
    }

    @Test
    void ledgerWithoutCursorAsksFirstPage() throws Exception {
        given(queryService.getLedger(BOT_ID, null)).willReturn(new CursorPage<>(List.of(), null));

        mockMvc.perform(asClient(get("/api/v1/bots/7/token-ledger")))
            .andExpect(status().isOk());

        verify(queryService).getLedger(BOT_ID, null);
    }

    @Test
    void requiresLogin() throws Exception {
        mockMvc.perform(get("/api/v1/bots/7/wallet"))
            .andExpect(status().isUnauthorized());

        verifyNoInteractions(chatbotService, queryService);
    }

    @Test
    void nonNumericBotIdIs400() throws Exception {
        mockMvc.perform(asClient(get("/api/v1/bots/abc/wallet")))
            .andExpect(status().isBadRequest());

        verify(chatbotService, org.mockito.Mockito.never()).requireOwnedBot(anyLong(), anyLong());
    }

    private static MockHttpServletRequestBuilder asClient(MockHttpServletRequestBuilder request) {
        return request.header("X-Dev-User-Id", "1").header("X-Dev-Role", "CLIENT");
    }
}
