package com.ragdesk.platform.payment.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class PaymentQueryAccess {

    private final AccountService accountService;
    private final ChatbotService chatbotService;

    public PaymentQueryAccess(AccountService accountService, ChatbotService chatbotService) {
        this.accountService = accountService;
        this.chatbotService = chatbotService;
    }

    public Scope requireScope(LoginUser actor) {
        if (actor == null) {
            throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
        }
        if (actor.role() == Role.ADMIN) {
            return new OperatorScope();
        }
        if (actor.role() == Role.CLIENT) {
            return new CustomerScope(accountService.requireWorkspace(actor));
        }
        throw new BusinessException(CommonErrorCode.FORBIDDEN);
    }

    public List<Long> findOwnedBotIds(CustomerScope scope) {
        return chatbotService.findOwnedBotIds(scope.workspaceId());
    }

    public void requireDetailAccess(Scope scope, Long botId) {
        if (scope instanceof CustomerScope customer) {
            // 미존재 챗봇과 타 워크스페이스 챗봇은 공통 소유권 계약에 따라 404로 처리한다.
            chatbotService.requireOwnedBot(botId, customer.workspaceId());
        }
    }

    public sealed interface Scope permits OperatorScope, CustomerScope {}

    public record OperatorScope() implements Scope {}

    public record CustomerScope(Long workspaceId) implements Scope {}
}
