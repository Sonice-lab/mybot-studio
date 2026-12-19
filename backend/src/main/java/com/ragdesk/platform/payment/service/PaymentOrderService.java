package com.ragdesk.platform.payment.service;

import com.ragdesk.platform.application.dto.PayableQuote;
import com.ragdesk.platform.application.service.ProductionPaymentWorkSignalService;
import com.ragdesk.platform.application.service.QuotePaymentAccessService;
import com.ragdesk.platform.application.service.QuotePaymentAccessService.OrderSource;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.payment.error.PaymentErrorCode;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PaymentOrderService {

    private final QuotePaymentAccessService quotePaymentAccessService;
    private final ProductionPaymentQueryService productionPaymentQueryService;
    private final PaymentOrderRepository paymentOrderRepository;
    private final Clock clock;
    private final ProductionPaymentWorkSignalService productionPaymentWorkSignalService;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PaymentOrder createQuoteOrder(LoginUser actor, Long quoteId) {
        OrderSource source = quotePaymentAccessService.prepareQuoteOrder(actor, quoteId);
        PayableQuote quote = source.quote();
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        paymentOrderRepository.expireUnstartedQuoteOrders(quote.quoteId(), now);

        if (productionPaymentQueryService.hasUnresolvedOrder(quote.jobId())) {
            throw new BusinessException(PaymentErrorCode.PAYMENT_PENDING);
        }

        PaymentOrder order = PaymentOrder.create(
            source.botId(),
            quote.quoteId(),
            "PRODUCTION",
            quote.amount(),
            quote.currency(),
            "pay-" + UUID.randomUUID(),
            null,
            "챗봇 제작",
            clock.instant().truncatedTo(ChronoUnit.MICROS)
        );
        PaymentOrder savedOrder = paymentOrderRepository.save(order);

        productionPaymentWorkSignalService.appendPaymentChangedSignal(
            savedOrder.getQuoteId(),
            savedOrder.getBotId()
        );

        return savedOrder;
    }
}
