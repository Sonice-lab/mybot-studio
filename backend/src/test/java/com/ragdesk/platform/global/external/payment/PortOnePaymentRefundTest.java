package com.ragdesk.platform.global.external.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.SocketTimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

// #13 테스트 거래 취소 요청과 PgRefund 상태·금액 매핑 검증
class PortOnePaymentRefundTest {

    private static final String BASE_URL = "https://api.portone.io";
    private static final String PAYMENT_ID = "mybot-test-001";
    private static final String LOOKUP_URL =
        BASE_URL + "/payments/mybot-test-001?storeId=test-store";
    private static final String CANCEL_URL =
        BASE_URL + "/payments/mybot-test-001/cancel";
    private static final String REASON = "#13 테스트 전액 환불";
    private static final long AMOUNT = 1000L;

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
    void 테스트_거래의_전액_취소_요청과_응답_금액을_확인한다() {
        expectPaymentLookup("TEST");
        server.expect(requestTo(CANCEL_URL))
            .andExpect(method(HttpMethod.POST))
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(content().json("""
                {
                  "storeId": "test-store",
                  "amount": 1000,
                  "reason": "#13 테스트 전액 환불"
                }
                """))
            .andRespond(withSuccess("""
                {"cancellation":{"status":"SUCCEEDED","totalAmount":1000}}
                """, MediaType.APPLICATION_JSON));

        assertThat(gateway.refund(PAYMENT_ID, AMOUNT, REASON))
            .isEqualTo(new PgRefund(PAYMENT_ID, PgStatus.SUCCEEDED, AMOUNT));
    }

    @ParameterizedTest
    @CsvSource({
        "FAILED, 1000, FAILED",
        "REQUESTED, 1000, PENDING",
        "SUCCEEDED, 200, PENDING"
    })
    void 취소_상태와_금액을_확인해_확정되지_않은_금액은_영으로_반환한다(
        String cancellationStatus, long cancelledAmount, PgStatus expectedStatus
    ) {
        expectPaymentLookup("TEST");
        server.expect(requestTo(CANCEL_URL))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withSuccess("""
                {"cancellation":{"status":"%s","totalAmount":%d}}
                """.formatted(cancellationStatus, cancelledAmount), MediaType.APPLICATION_JSON));

        assertThat(gateway.refund(PAYMENT_ID, AMOUNT, REASON))
            .isEqualTo(new PgRefund(PAYMENT_ID, expectedStatus, 0));
    }

    @Test
    void 취소_요청이_시간_초과하면_미확정으로_유지한다() {
        expectPaymentLookup("TEST");
        server.expect(requestTo(CANCEL_URL))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withException(new SocketTimeoutException("test timeout")));

        assertThat(gateway.refund(PAYMENT_ID, AMOUNT, REASON))
            .isEqualTo(new PgRefund(PAYMENT_ID, PgStatus.PENDING, 0));
    }

    @Test
    void 실연동_결제는_조회만_하고_취소를_요청하지_않는다() {
        expectPaymentLookup("LIVE");

        assertThat(gateway.refund(PAYMENT_ID, AMOUNT, REASON))
            .isEqualTo(new PgRefund(PAYMENT_ID, PgStatus.FAILED, 0));
    }

    private void expectPaymentLookup(String channelType) {
        server.expect(requestTo(LOOKUP_URL))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess("""
                {
                  "id": "mybot-test-001",
                  "storeId": "test-store",
                  "channel": {"type": "%s"},
                  "status": "PAID"
                }
                """.formatted(channelType), MediaType.APPLICATION_JSON));
    }
}
