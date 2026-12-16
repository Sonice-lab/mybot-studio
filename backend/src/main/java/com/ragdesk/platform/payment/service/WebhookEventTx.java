package com.ragdesk.platform.payment.service;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.payment.entity.PgEvent;
import com.ragdesk.platform.payment.error.PaymentErrorCode;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import com.ragdesk.platform.payment.repository.PgEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WebhookEventTx {

    private final PaymentOrderRepository orders;
    private final PgEventRepository events;
    private final Clock clock;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Claim claim(String paymentId, String eventKey, String eventType) {
        Long orderId = orders.findIdByPgPaymentId(paymentId).orElse(null);
        if (orderId == null) {
            return new Claim(null, false);
        }

        orders.findByIdForUpdate(orderId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        Instant now = now();
        PgEvent event = events.findByProviderEventKey(eventKey)
            .orElseGet(() -> PgEvent.receive(orderId, eventKey, eventType, now));

        if (!orderId.equals(event.getOrderId()) || !eventType.equals(event.getEventType())) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
        if ("PROCESSED".equals(event.getStatus())) {
            return new Claim(orderId, false);
        }
        if ("PROCESSING".equals(event.getStatus())) {
            throw new BusinessException(PaymentErrorCode.WEBHOOK_PROCESSING_UNAVAILABLE);
        }

        event.startProcessing(now);
        events.saveAndFlush(event);
        return new Claim(orderId, true);
    }

    @Transactional
    public void processed(String eventKey) {
        requireEvent(eventKey).markProcessed(now());
    }

    @Transactional
    public void failed(String eventKey) {
        requireEvent(eventKey).markFailed(now());
    }

    private PgEvent requireEvent(String eventKey) {
        return events.findByProviderEventKey(eventKey)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    public record Claim(Long orderId, boolean shouldProcess) {
    }
}
