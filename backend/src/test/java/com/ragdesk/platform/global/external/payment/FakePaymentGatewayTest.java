package com.ragdesk.platform.global.external.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

class FakePaymentGatewayTest {

    private final FakePaymentGateway gateway = new FakePaymentGateway();

    @Test
    void unknownPaymentIsPendingUntilConfirmed() {
        assertThat(gateway.getPayment("pay-1").status()).isEqualTo(PgStatus.PENDING);

        PgPayment confirmed = gateway.confirm("pay-1", 10_000, "fake-token-1");

        assertThat(confirmed.status()).isEqualTo(PgStatus.SUCCEEDED);
        assertThat(gateway.getPayment("pay-1"))
            .isEqualTo(new PgPayment("pay-1", PgStatus.SUCCEEDED, 10_000, "KRW"));
    }

    // 실패·미확정 상황 테스트: 미리 넣어 둔 결과가 승인 결과로 나옴
    @Test
    void presetResultIsReturnedOnConfirm() {
        gateway.setPayment(new PgPayment("pay-2", PgStatus.FAILED, 10_000, "KRW"));

        assertThat(gateway.confirm("pay-2", 10_000, "fake-token-2").status())
            .isEqualTo(PgStatus.FAILED);
    }

    @Test
    void webhookSignatureMustMatch() {
        assertThat(gateway.verifyWebhook(
            "{}",
            Map.of("webhook-signature", FakePaymentGateway.VALID_SIGNATURE)
        )).isTrue();
        assertThat(gateway.verifyWebhook("{}", Map.of("webhook-signature", "wrong"))).isFalse();
        assertThat(gateway.verifyWebhook("{}", Map.of())).isFalse();
    }
}
