package com.ragdesk.platform.payment.entity;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class PaymentOrderTest {

    @Test
    void 신규_충전_주문은_금액과_수량을_보존하고_생성_시각부터_30분간_유효하다() {
        Instant now = Instant.parse("2026-12-16T01:00:00Z");

        PaymentOrder order = PaymentOrder.create(
            10L, null, "TOKEN", 5000L, "KRW", "test-payment-001", 50, "토큰 50개", now
        );

        assertThat(order.getBotId()).isEqualTo(10L);
        assertThat(order.getQuoteId()).isNull();
        assertThat(order.getKind()).isEqualTo("TOKEN");
        assertThat(order.getAmount()).isEqualTo(5000L);
        assertThat(order.getCurrency()).isEqualTo("KRW");
        assertThat(order.getPgPaymentId()).isEqualTo("test-payment-001");
        assertThat(order.getTokenQuantity()).isEqualTo(50);
        assertThat(order.getProductName()).isEqualTo("토큰 50개");
        assertThat(order.getStatus()).isEqualTo("CREATED");
        assertThat(order.getPendingSlot()).isEqualTo(1);
        assertThat(order.getApprovalCommittedAt()).isNull();
        assertThat(order.getCreatedAt()).isEqualTo(now);
        assertThat(order.getUpdatedAt()).isEqualTo(now);
        assertThat(order.getExpiresAt()).isEqualTo(Instant.parse("2026-12-16T01:30:00Z"));
    }
}
