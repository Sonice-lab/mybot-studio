package com.ragdesk.platform.global.external.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

// #13 고정 테스트 벡터로 웹훅 원문과 서명 검증
class PortOneWebhookVerifierTest {

    private static final String SECRET = "whsec_bXlib3QtdGVzdC13ZWJob29rLXNlY3JldC0xMjM0NTY3";
    private static final String BODY = "{\"type\":\"Transaction.Paid\"}";
    private static final String SIGNATURE = "v1,oxnk+SpZeun0Wm62T7bw9YkSifmu+O8QutA2Yyv6nb8=";
    private static final Instant SENT_AT = Instant.ofEpochSecond(1_700_000_000L);

    @Test
    void 올바른_서명과_원문을_검증한다() {
        assertThat(verifierAt(SENT_AT).verify(BODY, headers(SIGNATURE))).isTrue();
    }

    @Test
    void 원문의_공백이_바뀌면_거절한다() {
        assertThat(verifierAt(SENT_AT).verify(BODY + " ", headers(SIGNATURE))).isFalse();
    }

    @Test
    void 여러_서명_중_하나가_일치하면_통과한다() {
        assertThat(verifierAt(SENT_AT).verify(
            BODY, headers("v1,not-base64! " + SIGNATURE)
        )).isTrue();
    }

    @Test
    void 서명이_없거나_일치하지_않으면_거절한다() {
        PortOneWebhookVerifier verifier = verifierAt(SENT_AT);

        assertThat(verifier.verify(BODY, Map.of())).isFalse();
        assertThat(verifier.verify(BODY, headers("v1,AAAAAAAA"))).isFalse();
    }

    @Test
    void 허용_시각은_앞뒤_5분이고_경계를_넘으면_거절한다() {
        assertThat(verifierAt(SENT_AT.plusSeconds(300)).verify(BODY, headers(SIGNATURE))).isTrue();
        assertThat(verifierAt(SENT_AT.minusSeconds(300)).verify(BODY, headers(SIGNATURE))).isTrue();
        assertThat(verifierAt(SENT_AT.plusSeconds(301)).verify(BODY, headers(SIGNATURE))).isFalse();
        assertThat(verifierAt(SENT_AT.minusSeconds(301)).verify(BODY, headers(SIGNATURE))).isFalse();
    }

    private PortOneWebhookVerifier verifierAt(Instant now) {
        return new PortOneWebhookVerifier(SECRET, Clock.fixed(now, ZoneOffset.UTC));
    }

    private Map<String, String> headers(String signature) {
        return Map.of(
            "webhook-id", "evt-test",
            "webhook-timestamp", "1700000000",
            "webhook-signature", signature
        );
    }
}
