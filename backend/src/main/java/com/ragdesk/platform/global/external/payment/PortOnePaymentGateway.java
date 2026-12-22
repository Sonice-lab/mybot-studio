package com.ragdesk.platform.global.external.payment;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.OptionalLong;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClientResponseException;

// #13 포트원 V2 테스트 결제 조회·승인·환불 및 웹훅 검증
@Slf4j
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

        // #13 포트원 승인 호출의 시작과 결과만 기록하고 토큰과 HTTP 원문은 제외한다.
        log.info("PortOne confirm start pgPaymentId={}", paymentId);

        try {
            ResponseEntity<JsonNode> response = restClient.post()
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
                .toEntity(JsonNode.class);

            JsonNode body = response.getBody();
            PgPayment result = body == null
                ? pending(paymentId)
                : successOrPending(paymentId, amount, CURRENCY, body);

            log.info(
                "PortOne confirm response pgPaymentId={} httpStatus={} approvalStatus={}",
                paymentId,
                response.getStatusCode().value(),
                result.status()
            );
            return result;
        } catch (RestClientResponseException exception) {
            log.info(
                "PortOne confirm HTTP error pgPaymentId={} httpStatus={} errorCode={}",
                paymentId,
                exception.getStatusCode().value(),
                confirmationErrorCode(exception)
            );
            return pending(paymentId);
        } catch (RestClientException exception) {
            // #13 통신 오류만으로 승인 실패를 확정할 수 없어 기존 조회 경로로 이어간다.
            log.info(
                "PortOne confirm client error pgPaymentId={} exceptionType={}",
                paymentId,
                exception.getClass().getSimpleName()
            );
            return pending(paymentId);
        }
    }

    // #13 원문이나 오류 메시지 대신 정해진 형식의 포트원 오류 코드만 기록한다.
    private String confirmationErrorCode(RestClientResponseException exception) {
        try {
            JsonNode error = exception.getResponseBodyAs(JsonNode.class);
            if (error != null) {
                String type = text(error.path("type"));
                if (type != null && type.matches("[A-Z][A-Z0-9_]{0,63}")) {
                    return type;
                }
            }
        } catch (RestClientException | IllegalStateException ignored) {
            // 오류 응답을 읽을 수 없어도 기존 PENDING 처리를 이어간다.
        }
        return "UNAVAILABLE";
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

    /**
     * #69 환불 대조: 결제 조회 응답의 취소 내역에서 성공한 취소 금액만 더한다.
     * 진행 중(REQUESTED)이거나 금액을 알 수 없는 취소가 있거나, 응답이 애매하면 비어 있다 (실패로 단정하지 않음).
     */
    @Override
    public OptionalLong getCancelledAmount(String paymentId) {
        try {
            JsonNode payment = lookupPayment(paymentId);
            if (!isTestPayment(paymentId, payment)) {
                return OptionalLong.empty();
            }
            String status = text(payment.path("status"));
            boolean paid = "PAID".equals(status);
            if (!paid && !"PARTIAL_CANCELLED".equals(status) && !"CANCELLED".equals(status)) {
                return OptionalLong.empty();
            }
            long succeeded = 0;
            JsonNode cancellations = payment.path("cancellations");
            if (!cancellations.isMissingNode() && !cancellations.isNull()) {
                if (!cancellations.isArray()) {
                    return OptionalLong.empty();
                }
                for (JsonNode cancellation : cancellations) {
                    String cancellationStatus = text(cancellation.path("status"));
                    if ("FAILED".equals(cancellationStatus)) {
                        continue;
                    }
                    JsonNode amount = cancellation.path("totalAmount");
                    if (!"SUCCEEDED".equals(cancellationStatus) || !amount.isIntegralNumber()
                        || !amount.canConvertToLong() || amount.asLong() <= 0) {
                        return OptionalLong.empty(); // 진행 중이거나 금액을 알 수 없는 취소
                    }
                    succeeded += amount.asLong();
                }
            }
            if (!paid && succeeded == 0) {
                return OptionalLong.empty(); // 취소 상태인데 성공한 취소 내역이 없음
            }
            // 결제 금액에 기록된 취소 누적액이 있으면 내역 합계와 같아야 함
            JsonNode recorded = payment.path("amount").path("cancelled");
            if (recorded.isIntegralNumber() && recorded.asLong() != succeeded) {
                return OptionalLong.empty();
            }
            return OptionalLong.of(succeeded);
        } catch (RestClientException exception) {
            return OptionalLong.empty();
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
