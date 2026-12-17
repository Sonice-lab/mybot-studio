package com.ragdesk.platform.global.external.payment;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

// #13 포트원 V2 테스트 결제 조회·승인. 환불과 웹훅 검증을 추가한 뒤 prod 게이트웨이로 등록한다.
public class PortOnePaymentGateway {

    private static final String CURRENCY = "KRW";

    private final RestClient restClient;
    private final String storeId;

    public PortOnePaymentGateway(RestClient restClient, String storeId) {
        this.restClient = restClient;
        this.storeId = storeId;
    }

    public PgPayment getPayment(String paymentId) {
        try {
            JsonNode response = restClient.get()
                .uri("/payments/{paymentId}?storeId={storeId}", paymentId, storeId)
                .retrieve()
                .body(JsonNode.class);

            if (response == null
                || !paymentId.equals(text(response.path("id")))
                || !storeId.equals(text(response.path("storeId")))
                || !"TEST".equals(text(response.path("channel").path("type")))) {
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
