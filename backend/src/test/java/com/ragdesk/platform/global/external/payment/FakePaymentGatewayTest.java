package com.ragdesk.platform.global.external.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;

class FakePaymentGatewayTest {

    private final FakePaymentGateway gateway = new FakePaymentGateway();

    @Test
    void unknownPaymentIsPendingUntilConfirmed() {
        assertThat(gateway.getPayment("pay-1").status()).isEqualTo(PgStatus.PENDING);

        PgPayment confirmed = gateway.confirm("pay-1", 10_000, "fake-token-1");

        assertThat(confirmed.status()).isEqualTo(PgStatus.SUCCEEDED);
        assertThat(confirmed.paymentId()).isEqualTo("pay-1");
        assertThat(confirmed.amount()).isEqualTo(10_000);
        assertThat(confirmed.currency()).isEqualTo("KRW");
        assertThat(confirmed.pgTransactionId()).isEqualTo("fake-tx-pay-1");
        assertThat(confirmed.paidAt()).isNotNull();
        assertThat(gateway.getPayment("pay-1")).isEqualTo(confirmed);
    }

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

    @Test
    void partialRefundsAccumulateInCancelledAmount() {
        assertThat(gateway.getCancelledAmount("fake-pay-1")).isEqualTo(OptionalLong.of(0));

        gateway.refund("fake-pay-1", 300, "부분 환불");
        gateway.refund("fake-pay-1", 200, "부분 환불");

        assertThat(gateway.getCancelledAmount("fake-pay-1")).isEqualTo(OptionalLong.of(500));
        gateway.failCancelledLookup("fake-pay-1");
        assertThat(gateway.getCancelledAmount("fake-pay-1")).isEmpty();
    }
}
