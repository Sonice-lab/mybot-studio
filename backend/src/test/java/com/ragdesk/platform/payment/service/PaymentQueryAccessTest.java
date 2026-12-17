package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.payment.service.PaymentQueryAccess.CustomerScope;
import com.ragdesk.platform.payment.service.PaymentQueryAccess.OperatorScope;
import java.util.List;
import org.junit.jupiter.api.Test;

class PaymentQueryAccessTest {

    private final AccountService accountService = mock(AccountService.class);
    private final ChatbotService chatbotService = mock(ChatbotService.class);
    private final PaymentQueryAccess access = new PaymentQueryAccess(accountService, chatbotService);

    @Test
    void rejectsAnUnauthenticatedActorBeforeOwnershipLookup() {
        assertThatThrownBy(() -> access.requireScope(null))
            .isInstanceOf(BusinessException.class);
        verifyNoInteractions(accountService, chatbotService);
    }

    @Test
    void resolvesCustomerScopeFromTheAuthenticatedWorkspace() {
        LoginUser customer = new LoginUser(10L, Role.CLIENT);
        when(accountService.requireWorkspace(customer)).thenReturn(20L);
        when(chatbotService.findOwnedBotIds(20L)).thenReturn(List.of(30L));

        var scope = access.requireScope(customer);

        assertThat(scope).isEqualTo(new CustomerScope(20L));
        assertThat(access.findOwnedBotIds((CustomerScope) scope)).containsExactly(30L);
    }

    @Test
    void checksCustomerOwnershipUsingTheResolvedWorkspace() {
        access.requireDetailAccess(new CustomerScope(20L), 30L);

        verify(chatbotService).requireOwnedBot(30L, 20L);
    }

    @Test
    void propagatesTheOwnershipNotFoundError() {
        var notFound = new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        doThrow(notFound).when(chatbotService).requireOwnedBot(30L, 20L);

        assertThatThrownBy(() -> access.requireDetailAccess(new CustomerScope(20L), 30L))
            .isSameAs(notFound);
    }

    @Test
    void grantsOperatorScopeWithoutLookingUpCustomerOwnership() {
        var scope = access.requireScope(new LoginUser(10L, Role.ADMIN));

        assertThat(scope).isInstanceOf(OperatorScope.class);
        access.requireDetailAccess(scope, 30L);
        verifyNoInteractions(accountService, chatbotService);
    }
}
