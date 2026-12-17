package com.ragdesk.platform.global.external.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.SocketTimeoutException;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

// #13 포트원 조회·승인 요청과 결제 상태 매핑 검증
class PortOnePaymentGatewayTest {

    private static final String BASE_URL = "https://api.portone.io";
    private static final String PAYMENT_ID = "mybot-test-001";
    private static final String LOOKUP_URL =
        BASE_URL + "/payments/mybot-test-001?storeId=test-store";
    private static final String CONFIRM_URL =
        BASE_URL + "/payments/mybot-test-001/confirm";
    private static final Instant PAID_AT = Instant.parse("2026-12-16T09:45:37.486296943Z");

    private MockRestServiceServer server;
    private PortOnePaymentGateway gateway;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        gateway = new PortOnePaymentGateway(builder.build(), "test-store");
    }

    @AfterEach
    void verifyRequests() {
        server.verify();
    }

    @Test
    void 결제_조회에서_PG_거래_ID와_금액_통화_결제_시각을_매핑한다() {
        server.expect(once(), requestTo(LOOKUP_URL))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess("""
                {
                  "id": "mybot-test-001",
                  "storeId": "test-store",
                  "channel": {"type": "TEST"},
                  "status": "PAID",
                  "transactionId": "portone-transaction-id",
                  "pgTxId": "pg-transaction-id",
                  "amount": {"total": 1000},
                  "currency": "KRW",
                  "paidAt": "2026-12-16T09:45:37.486296943Z"
                }
                """, MediaType.APPLICATION_JSON));

        assertThat(gateway.getPayment(PAYMENT_ID)).isEqualTo(new PgPayment(
            PAYMENT_ID, PgStatus.SUCCEEDED, 1000L, "KRW", "pg-transaction-id", PAID_AT
        ));
    }

    @Test
    void 처리_대기_상태는_미확정으로_반환한다() {
        server.expect(requestTo(LOOKUP_URL)).andRespond(withSuccess("""
            {
              "id": "mybot-test-001",
              "storeId": "test-store",
              "channel": {"type": "TEST"},
              "status": "READY"
            }
            """, MediaType.APPLICATION_JSON));

        assertThat(gateway.getPayment(PAYMENT_ID).status()).isEqualTo(PgStatus.PENDING);
    }

    @Test
    void 같은_테스트_거래의_조회_실패_상태는_확정_실패로_반환한다() {
        server.expect(requestTo(LOOKUP_URL)).andRespond(withSuccess("""
            {
              "id": "mybot-test-001",
              "storeId": "test-store",
              "channel": {"type": "TEST"},
              "status": "FAILED"
            }
            """, MediaType.APPLICATION_JSON));

        assertThat(gateway.getPayment(PAYMENT_ID).status()).isEqualTo(PgStatus.FAILED);
    }

    @Test
    void 다른_상점_거래는_실패로_확정하지_않는다() {
        server.expect(requestTo(LOOKUP_URL)).andRespond(withSuccess("""
            {
              "id": "mybot-test-001",
              "storeId": "another-store",
              "channel": {"type": "TEST"},
              "status": "FAILED"
            }
            """, MediaType.APPLICATION_JSON));

        assertThat(gateway.getPayment(PAYMENT_ID).status()).isEqualTo(PgStatus.PENDING);
    }

    @Test
    void 수동_승인에는_결제_토큰과_금액_및_테스트_조건을_전달한다() {
        server.expect(requestTo(CONFIRM_URL))
            .andExpect(method(HttpMethod.POST))
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(content().json("""
                {
                  "storeId": "test-store",
                  "paymentToken": "test-token",
                  "totalAmount": 1000,
                  "currency": "KRW",
                  "isTest": true
                }
                """))
            .andRespond(withSuccess("""
                {
                  "pgTxId": "pg-transaction-id",
                  "paidAt": "2026-12-16T09:45:37.486296943Z"
                }
                """, MediaType.APPLICATION_JSON));

        assertThat(gateway.confirm(PAYMENT_ID, 1000L, "test-token")).isEqualTo(new PgPayment(
            PAYMENT_ID, PgStatus.SUCCEEDED, 1000L, "KRW", "pg-transaction-id", PAID_AT
        ));
    }

    @Test
    void 승인_요청이_시간_초과하면_미확정으로_반환한다() {
        server.expect(requestTo(CONFIRM_URL))
            .andRespond(withException(new SocketTimeoutException("test timeout")));

        assertThat(gateway.confirm(PAYMENT_ID, 1000L, "test-token").status())
            .isEqualTo(PgStatus.PENDING);
    }

    @Test
    void 결제_조회_HTTP_오류는_결제_실패로_확정하지_않는다() {
        server.expect(requestTo(LOOKUP_URL))
            .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(gateway.getPayment(PAYMENT_ID).status()).isEqualTo(PgStatus.PENDING);
    }
}
