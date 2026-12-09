package com.ragdesk.platform.token.controller;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.token.dto.LedgerView;
import com.ragdesk.platform.token.dto.WalletView;
import com.ragdesk.platform.token.service.TokenWalletQueryService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 지갑·원장 조회 (#29, API-06-09·06-10)
// 순서: 워크스페이스 → 소유권(남의 챗봇 404) → 조회. 소유권을 커서 검사보다 먼저 봐서 남의 챗봇 존재 여부를 드러내지 않음
@RestController
@RequestMapping("/api/v1/bots/{botId}")
public class TokenWalletController {

    private final AccountService accountService;
    private final ChatbotService chatbotService;
    private final TokenWalletQueryService queryService;

    public TokenWalletController(AccountService accountService, ChatbotService chatbotService,
                                 TokenWalletQueryService queryService) {
        this.accountService = accountService;
        this.chatbotService = chatbotService;
        this.queryService = queryService;
    }

    // API-06-09
    @GetMapping("/wallet")
    public ApiResponse<WalletView> wallet(@AuthenticationPrincipal LoginUser loginUser,
                                          @PathVariable(name = "botId") Long botId) {
        requireOwner(loginUser, botId);
        return ApiResponse.of(queryService.getWallet(botId));
    }

    // API-06-10. cursor 없으면 첫 페이지
    @GetMapping("/token-ledger")
    public ApiResponse<CursorPage<LedgerView>> ledger(@AuthenticationPrincipal LoginUser loginUser,
                                                      @PathVariable(name = "botId") Long botId,
                                                      @RequestParam(name = "cursor", required = false) String cursor) {
        requireOwner(loginUser, botId);
        return ApiResponse.of(queryService.getLedger(botId, cursor));
    }

    private void requireOwner(LoginUser loginUser, Long botId) {
        Long workspaceId = accountService.requireWorkspace(loginUser);
        chatbotService.requireOwnedBot(botId, workspaceId);
    }
}
