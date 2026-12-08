package com.ragdesk.platform.account.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import org.junit.jupiter.api.Test;

class SignedCookieCodecTest {

    private static final String SECRET = "test-only-jwt-secret-0123456789abcdef";
    private static final Instant NOW = Instant.parse("2026-12-04T03:00:00Z");
    private static final Instant EXPIRES = NOW.plusSeconds(180);
    private static final byte[] CONTENT = "state=abc123".getBytes(StandardCharsets.UTF_8);

    private final SignedCookieCodec codec = new SignedCookieCodec(SignedCookieCodec.deriveKey(SECRET, "oauth2-request"));

    @Test
    void roundTripBeforeExpiry() {
        String signed = codec.sign(CONTENT, EXPIRES);

        assertThat(codec.verify(signed, NOW.plusSeconds(179))).hasValueSatisfying(v -> assertThat(v).isEqualTo(CONTENT));
    }

    @Test
    void rejectsAtOrAfterExpiry() {
        String signed = codec.sign(CONTENT, EXPIRES);

        assertThat(codec.verify(signed, EXPIRES)).isEmpty();             // 정각도 만료
        assertThat(codec.verify(signed, EXPIRES.plusSeconds(60))).isEmpty();
    }

    @Test
    void rejectsTamperedContentOrSignature() {
        String signed = codec.sign(CONTENT, EXPIRES);
        int dot = signed.indexOf('.');

        assertThat(codec.verify(flipCharAt(signed, dot - 3), NOW)).isEmpty(); // 내용(만료 시각 포함) 변조
        assertThat(codec.verify(flipCharAt(signed, dot + 3), NOW)).isEmpty(); // 서명 변조
    }

    @Test
    void rejectsValueSignedForAnotherPurpose() {
        SignedCookieCodec otherPurpose = new SignedCookieCodec(SignedCookieCodec.deriveKey(SECRET, "something-else"));

        assertThat(codec.verify(otherPurpose.sign(CONTENT, EXPIRES), NOW)).isEmpty();
    }

    @Test
    void rejectsMalformedValues() {
        assertThat(codec.verify(null, NOW)).isEmpty();
        assertThat(codec.verify("", NOW)).isEmpty();
        assertThat(codec.verify("no-dot", NOW)).isEmpty();
        assertThat(codec.verify("a.b.c", NOW)).isEmpty();
        assertThat(codec.verify("!!!.###", NOW)).isEmpty();
    }

    // 중간 글자를 다른 글자로 바꿈 (마지막 글자는 base64 하위 비트가 버려질 수 있어 피함)
    private static String flipCharAt(String s, int i) {
        char replaced = s.charAt(i) == 'A' ? 'B' : 'A';
        return s.substring(0, i) + replaced + s.substring(i + 1);
    }

}
