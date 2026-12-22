package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.ragdesk.platform.account.AccountErrorCode;
import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import com.ragdesk.platform.token.service.TokenProduct;
import com.ragdesk.platform.token.service.TokenProductCatalog;
import java.time.Clock;
import java.util.Optional;
import org.junit.jupiter.api.Test;

// 충전 주문 생성의 탈퇴 신청 차단 위치 (#70). DB 없이 순서만 확인
class TokenPaymentOrderServiceTest {

    private final AccountService accountService = mock(AccountService.class);
    private final ChatbotService chatbotService = mock(ChatbotService.class);
    private final TokenProductCatalog productCatalog = mock(TokenProductCatalog.class);
    private final PaymentOrderRepository orderRepository = mock(PaymentOrderRepository.class);
    private final TokenPaymentOrderService service = new TokenPaymentOrderService(
        accountService, chatbotService, productCatalog, orderRepository, Clock.systemUTC());

    @Test
    void 탈퇴_신청한_고객은_챗봇을_잠그기_전에_막히고_주문도_만들지_않는다() {
        LoginUser actor = new LoginUser(1L, Role.CLIENT);
        given(productCatalog.find("T500")).willReturn(Optional.of(mock(TokenProduct.class)));
        given(accountService.requireWorkspace(actor)).willReturn(10L);
        willThrow(new BusinessException(AccountErrorCode.WITHDRAWAL_REQUESTED))
            .given(accountService).requireNewWorkAllowed(actor);

        assertThatThrownBy(() -> service.createOrder(actor, 7L, "T500"))
            .isInstanceOf(BusinessException.class);

        verify(chatbotService, never()).lockChargeableBot(any(), any());
        verify(orderRepository, never()).save(any());
    }
}
