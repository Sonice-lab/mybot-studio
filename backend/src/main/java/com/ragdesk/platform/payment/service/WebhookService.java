package com.ragdesk.platform.payment.service;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.global.external.payment.PgPayment;
import com.ragdesk.platform.global.external.payment.PgStatus;
import com.ragdesk.platform.payment.error.PaymentErrorCode;
import com.ragdesk.platform.payment.service.WebhookEventTx.Claim;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class WebhookService {

    private final ObjectProvider<PaymentGateway> paymentGatewayProvider;
    private final ObjectMapper objectMapper;
    private final WebhookEventTx webhookEventTx;
    private final PaymentConfirmationTx paymentConfirmationTx;

    @Transactional(propagation = Propagation.NEVER)
    public void receive(String rawBody, Map<String, String> signatureHeaders) {
        PaymentGateway paymentGateway = paymentGatewayProvider.getIfAvailable();
        if (paymentGateway == null) {
            throw new BusinessException(PaymentErrorCode.PAYMENT_GATEWAY_UNAVAILABLE);
        }

        if (!paymentGateway.verifyWebhook(rawBody, signatureHeaders)) {
            throw invalidRequest();
        }

        String eventKey = signatureHeaders.get("webhook-id");
        if (eventKey == null || eventKey.isBlank() || eventKey.length() > 200) {
            throw invalidRequest();
        }

        JsonNode event = readEvent(rawBody);
        String eventType = requiredText(event.path("type"), 64);
        if (!"Transaction.Paid".equals(eventType) && !"Transaction.Failed".equals(eventType)) {
            return;
        }

        String paymentId = requiredText(event.path("data").path("paymentId"), 128);
        Claim claim = webhookEventTx.claim(paymentId, eventKey, eventType);
        if (!claim.shouldProcess()) {
            return;
        }

        try {
            PgPayment lookup = paymentGateway.getPayment(paymentId);
            if (lookup.status() == PgStatus.PENDING
                || (lookup.status() == PgStatus.SUCCEEDED
                && paymentConfirmationTx.confirm(claim.orderId(), lookup, null).isEmpty())) {
                throw new BusinessException(PaymentErrorCode.WEBHOOK_PROCESSING_UNAVAILABLE);
            }
            if (lookup.status() == PgStatus.FAILED
                && !paymentConfirmationTx.recordFailure(claim.orderId(), lookup)) {
                throw new BusinessException(PaymentErrorCode.WEBHOOK_PROCESSING_UNAVAILABLE);
            }
            webhookEventTx.processed(eventKey);
        } catch (RuntimeException exception) {
            webhookEventTx.failed(eventKey);
            throw exception;
        }
    }

    private JsonNode readEvent(String rawBody) {
        try {
            JsonNode event = objectMapper.readTree(rawBody);
            if (event == null || !event.isObject()) {
                throw invalidRequest();
            }
            return event;
        } catch (JacksonException exception) {
            throw invalidRequest();
        }
    }

    private String requiredText(JsonNode node, int maxLength) {
        if (!node.isTextual()) {
            throw invalidRequest();
        }

        String value = node.asText();
        if (value.isBlank() || value.length() > maxLength) {
            throw invalidRequest();
        }
        return value;
    }

    private BusinessException invalidRequest() {
        return new BusinessException(CommonErrorCode.VALIDATION_FAILED);
    }
}
