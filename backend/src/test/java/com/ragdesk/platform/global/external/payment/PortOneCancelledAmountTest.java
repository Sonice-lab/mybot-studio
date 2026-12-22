package com.ragdesk.platform.global.external.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.SocketTimeoutException;
import java.util.OptionalLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

// #69 환불 대조: 결제 조회 응답에서 성공한 취소 누적액 계산
class PortOneCancelledAmountTest {

    private static final String BASE_URL = "https://api.portone.io";
    private static final String PAYMENT_ID = "mybot-test-001";
    private static final String LOOKUP_URL = BASE_URL + "/payments/mybot-test-001?storeId=test-store";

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
    void 취소_내역이_없는_결제는_0이다() {
        expectLookup("TEST", "PAID", "", "");

        assertThat(gateway.getCancelledAmount(PAYMENT_ID)).isEqualTo(OptionalLong.of(0));
    }

    @Test
    void 성공한_취소만_더하고_실패한_취소는_뺀다() {
        expectLookup("TEST", "PARTIAL_CANCELLED", """
            ,"cancellations":[
              {"status":"SUCCEEDED","totalAmount":300},
              {"status":"FAILED","totalAmount":100},
              {"status":"SUCCEEDED","totalAmount":200}
            ]""", ",\"cancelled\":500");

        assertThat(gateway.getCancelledAmount(PAYMENT_ID)).isEqualTo(OptionalLong.of(500));
    }

    @Test
    void 진행_중인_취소가_있으면_판단하지_않는다() {
        expectLookup("TEST", "PARTIAL_CANCELLED", """
            ,"cancellations":[
              {"status":"SUCCEEDED","totalAmount":300},
              {"status":"REQUESTED","totalAmount":200}
            ]""", "");

        assertThat(gateway.getCancelledAmount(PAYMENT_ID)).isEmpty();
    }

    @Test
    void 기록된_취소_누적액과_내역_합계가_다르면_판단하지_않는다() {
        expectLookup("TEST", "PARTIAL_CANCELLED", """
            ,"cancellations":[{"status":"SUCCEEDED","totalAmount":300}]""", ",\"cancelled\":500");

        assertThat(gateway.getCancelledAmount(PAYMENT_ID)).isEmpty();
    }

    @Test
    void 실연동_결제는_판단하지_않는다() {
        expectLookup("LIVE", "PAID", "", "");

        assertThat(gateway.getCancelledAmount(PAYMENT_ID)).isEmpty();
    }

    @Test
    void 조회가_시간_초과하면_판단하지_않는다() {
        server.expect(requestTo(LOOKUP_URL))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withException(new SocketTimeoutException("test timeout")));

        assertThat(gateway.getCancelledAmount(PAYMENT_ID)).isEmpty();
    }

    private void expectLookup(String channelType, String status, String cancellations, String cancelledField) {
        server.expect(requestTo(LOOKUP_URL))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess("""
                {
                  "id": "mybot-test-001",
                  "storeId": "test-store",
                  "channel": {"type": "%s"},
                  "status": "%s",
                  "amount": {"total": 1000%s}%s
                }
                """.formatted(channelType, status, cancelledField, cancellations), MediaType.APPLICATION_JSON));
    }
}
