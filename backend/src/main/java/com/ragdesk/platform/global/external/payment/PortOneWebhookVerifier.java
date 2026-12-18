package com.ragdesk.platform.global.external.payment;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

// #13 포트원 V2 Standard Webhooks 원문 검증
final class PortOneWebhookVerifier {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String SECRET_PREFIX = "whsec_";
    private static final String SIGNATURE_PREFIX = "v1,";
    private static final long TOLERANCE_SECONDS = Duration.ofMinutes(5).toSeconds();

    private final SecretKeySpec signingKey;
    private final Clock clock;

    PortOneWebhookVerifier(String webhookSecret, Clock clock) {
        String encodedKey = webhookSecret.startsWith(SECRET_PREFIX)
            ? webhookSecret.substring(SECRET_PREFIX.length())
            : webhookSecret;

        byte[] key;
        try {
            key = Base64.getDecoder().decode(encodedKey);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("포트원 웹훅 시크릿 형식이 올바르지 않습니다.");
        }
        if (key.length == 0) {
            throw new IllegalArgumentException("포트원 웹훅 시크릿이 비어 있습니다.");
        }

        this.signingKey = new SecretKeySpec(key, HMAC_ALGORITHM);
        this.clock = clock;
    }

    boolean verify(String rawBody, Map<String, String> headers) {
        if (rawBody == null || headers == null) {
            return false;
        }

        String eventId = headers.get("webhook-id");
        String timestamp = headers.get("webhook-timestamp");
        String signatures = headers.get("webhook-signature");
        if (eventId == null || eventId.isBlank()
            || timestamp == null || timestamp.isBlank()
            || signatures == null || signatures.isBlank()
            || !isRecent(timestamp)) {
            return false;
        }

        byte[] expected = sign(eventId + "." + timestamp + "." + rawBody);
        for (String signature : signatures.strip().split("\\s+")) {
            if (matchesSignature(signature, expected)) {
                return true;
            }
        }
        return false;
    }

    private boolean isRecent(String timestamp) {
        long eventSeconds;
        try {
            eventSeconds = Long.parseLong(timestamp);
        } catch (NumberFormatException exception) {
            return false;
        }

        long nowSeconds = clock.instant().getEpochSecond();
        return eventSeconds >= nowSeconds - TOLERANCE_SECONDS
            && eventSeconds <= nowSeconds + TOLERANCE_SECONDS;
    }

    private byte[] sign(String content) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(signingKey);
            return mac.doFinal(content.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("포트원 웹훅 서명 검증을 초기화할 수 없습니다.", exception);
        }
    }

    private boolean matchesSignature(String signature, byte[] expected) {
        if (!signature.startsWith(SIGNATURE_PREFIX)) {
            return false;
        }

        try {
            byte[] actual = Base64.getDecoder().decode(signature.substring(SIGNATURE_PREFIX.length()));
            return MessageDigest.isEqual(expected, actual);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
