package com.ragdesk.platform.payment.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import com.ragdesk.platform.token.service.TokenProduct;
import com.ragdesk.platform.token.service.TokenProductCatalog;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TokenPaymentOrderService {

    private final AccountService accountService;
    private final ChatbotService chatbotService;
    private final TokenProductCatalog productCatalog;
    private final PaymentOrderRepository orderRepository;
    private final Clock clock;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PaymentOrder createOrder(LoginUser actor, Long botId, String productCode) {
        if (actor == null) {
            throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
        }
        if (actor.role() != Role.CLIENT) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }

        TokenProduct product = productCatalog.find(productCode)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.VALIDATION_FAILED));

        Long workspaceId = accountService.requireWorkspace(actor);
        accountService.requireNewWorkAllowed(actor); // 탈퇴 신청 후 충전 차단 (#70). 챗봇 잠금보다 먼저 (회원 → 챗봇)
        chatbotService.lockChargeableBot(botId, workspaceId);

        PaymentOrder order = PaymentOrder.create(
            botId,
            null,
            "TOKEN",
            product.amount(),
            product.currency(),
            "pay-" + UUID.randomUUID(),
            product.quantity(),
            "토큰 " + product.quantity() + "개",
            clock.instant().truncatedTo(ChronoUnit.MICROS)
        );
        return orderRepository.save(order);
    }
}
