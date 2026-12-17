package com.ragdesk.platform.global.external.payment;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

// #13 포트원 V2 테스트 결제 조회·승인·환불 및 웹훅 검증
public class PortOnePaymentGateway implements PaymentGateway {

    private static final String CURRENCY = "KRW";

    private final RestClient restClient;
    private final String storeId;
    private final PortOneWebhookVerifier webhookVerifier;

    PortOnePaymentGateway(RestClient restClient, String storeId) {
        this(restClient, storeId, null);
    }

    PortOnePaymentGateway(
        RestClient restClient,
        String storeId,
        PortOneWebhookVerifier webhookVerifier
    ) {
        this.restClient = restClient;
        this.storeId = storeId;
        this.webhookVerifier = webhookVerifier;
    }

    public PgPayment getPayment(String paymentId) {
        try {
            JsonNode response = lookupPayment(paymentId);
            if (!isTestPayment(paymentId, response)) {
                return pending(paymentId);
            }


            String status = text(response.path("status"));
            if ("FAILED".equals(status)) {
                return new PgPayment(paymentId, PgStatus.FAILED, 0, CURRENCY);
            }
            if (!"PAID".equals(status)) {
                return pending(paymentId);
            }

            JsonNode total = response.path("amount").path("total");
            String currency = text(response.path("currency"));
            if (!total.isIntegralNumber() || !total.canConvertToLong()
                || total.asLong() <= 0 || currency == null) {
                return pending(paymentId);
            }

            return successOrPending(paymentId, total.asLong(), currency, response);
        } catch (RestClientException exception) {
            return pending(paymentId);
        }
    }

    public PgPayment confirm(String paymentId, long amount, String paymentToken) {
        if (amount <= 0 || paymentToken == null || paymentToken.isBlank()) {
            throw new IllegalArgumentException("유효한 승인 금액과 결제 토큰이 필요합니다.");
        }

        try {
            JsonNode response = restClient.post()
                .uri("/payments/{paymentId}/confirm", paymentId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of(
                    "storeId", storeId,
                    "paymentToken", paymentToken,
                    "totalAmount", amount,
                    "currency", CURRENCY,
                    "isTest", true
                ))
                .retrieve()
                .body(JsonNode.class);

            return response == null
                ? pending(paymentId)
                : successOrPending(paymentId, amount, CURRENCY, response);
        } catch (RestClientException exception) {
            // #13 승인 HTTP 오류만으로 거래 실패를 확정할 수 없으므로 서버 조회에 맡긴다.
            return pending(paymentId);
        }
    }

    /**
     * #13 포트원 테스트 거래에 대해 지정 금액만 취소한다.
     * 호출자는 환불 대상 금액을 확정하고 같은 건의 미확정 환불이 없는지 확인한다.
     */
    public PgRefund refund(String paymentId, long amount, String reason) {
        if (paymentId == null || paymentId.isBlank() || amount <= 0
            || reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("결제 ID, 양수인 환불 금액과 환불 사유가 필요합니다.");
        }

        try {
            JsonNode payment = lookupPayment(paymentId);
            if (payment == null || !payment.isObject()) {
                return new PgRefund(paymentId, PgStatus.PENDING, 0);
            }
            if (!isTestPayment(paymentId, payment)) {
                return new PgRefund(paymentId, PgStatus.FAILED, 0);
            }

            JsonNode response = restClient.post()
                .uri("/payments/{paymentId}/cancel", paymentId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("storeId", storeId, "amount", amount, "reason", reason))
                .retrieve()
                .body(JsonNode.class);

            return mapRefund(paymentId, amount, response);
        } catch (RestClientException exception) {
            // #13 HTTP 오류나 응답 유실만으로 취소 결과를 확정할 수 없다.
            return new PgRefund(paymentId, PgStatus.PENDING, 0);
        }
    }

    @Override
    public boolean verifyWebhook(String rawBody, Map<String, String> headers) {
        return webhookVerifier != null && webhookVerifier.verify(rawBody, headers);
    }

    private JsonNode lookupPayment(String paymentId) {
        return restClient.get()
            .uri("/payments/{paymentId}?storeId={storeId}", paymentId, storeId)
            .retrieve()
            .body(JsonNode.class);
    }

    private boolean isTestPayment(String paymentId, JsonNode response) {
        return response != null
            && paymentId.equals(text(response.path("id")))
            && storeId.equals(text(response.path("storeId")))
            && "TEST".equals(text(response.path("channel").path("type")));
    }

    private PgRefund mapRefund(String paymentId, long requestedAmount, JsonNode response) {
        if (response == null) {
            return new PgRefund(paymentId, PgStatus.PENDING, 0);
        }

        JsonNode cancellation = response.path("cancellation");
        String status = text(cancellation.path("status"));
        if ("FAILED".equals(status)) {
            return new PgRefund(paymentId, PgStatus.FAILED, 0);
        }

        JsonNode totalAmount = cancellation.path("totalAmount");
        if ("SUCCEEDED".equals(status) && totalAmount.isIntegralNumber()
            && totalAmount.canConvertToLong() && totalAmount.asLong() == requestedAmount) {
            return new PgRefund(paymentId, PgStatus.SUCCEEDED, totalAmount.asLong());
        }

        return new PgRefund(paymentId, PgStatus.PENDING, 0);
    }

    private PgPayment successOrPending(
        String paymentId, long amount, String currency, JsonNode response
    ) {
        String pgTransactionId = text(response.path("pgTxId"));
        String paidAt = text(response.path("paidAt"));

        if (pgTransactionId == null || paidAt == null) {
            return pending(paymentId);
        }

        try {
            return new PgPayment(
                paymentId, PgStatus.SUCCEEDED, amount, currency, pgTransactionId, Instant.parse(paidAt)
            );
        } catch (DateTimeParseException exception) {
            return pending(paymentId);
        }
    }

    private String text(JsonNode value) {
        if (!value.isTextual()) {
            return null;
        }
        String text = value.asText();
        return text.isBlank() ? null : text;
    }

    private PgPayment pending(String paymentId) {
        return new PgPayment(paymentId, PgStatus.PENDING, 0, CURRENCY);
    }
}
