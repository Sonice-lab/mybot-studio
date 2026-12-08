package com.ragdesk.platform.account.auth;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

// 브라우저에 맡겼다 돌려받는 값의 위조·재사용 방지 (HMAC-SHA256 서명 + 만료 시각)
// 형식: base64url(만료 epoch초 8바이트 + 내용) "." base64url(서명)
// 내용은 암호화하지 않음(읽을 수는 있음) → 비밀 값을 넣지 말 것
public final class SignedCookieCodec {

    private static final String ALGORITHM = "HmacSHA256";
    private static final int EXPIRY_BYTES = Long.BYTES; // 8
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final SecretKey key;

    public SignedCookieCodec(SecretKey key) {
        this.key = key;
    }

    // 하나의 비밀값에서 용도별 키를 만듦: HMAC(비밀값, 용도 이름)
    // JWT 서명 키를 그대로 다른 용도에 재사용하지 않기 위함 (키 분리)
    public static SecretKey deriveKey(String secret, String purpose) {
        SecretKey master = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
        return new SecretKeySpec(hmac(master, purpose.getBytes(StandardCharsets.UTF_8)), ALGORITHM);
    }

    public String sign(byte[] content, Instant expiresAt) {
        byte[] payload = ByteBuffer.allocate(EXPIRY_BYTES + content.length)
            .putLong(expiresAt.getEpochSecond())
            .put(content)
            .array();
        return ENCODER.encodeToString(payload) + "." + ENCODER.encodeToString(hmac(key, payload));
    }

    // 서명이 맞고 아직 만료 전이면 내용을 돌려줌. 하나라도 아니면 빈 값
    public Optional<byte[]> verify(String signed, Instant now) {
        if (signed == null) {
            return Optional.empty();
        }
        int dot = signed.indexOf('.');
        if (dot <= 0 || dot != signed.lastIndexOf('.')) {
            return Optional.empty();
        }
        byte[] payload;
        byte[] signature;
        try {
            payload = DECODER.decode(signed.substring(0, dot));
            signature = DECODER.decode(signed.substring(dot + 1));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }

        // 1) 서명부터 확인. 확인 전의 내용(만료 시각 포함)은 아무것도 믿지 않음
        if (!MessageDigest.isEqual(hmac(key, payload), signature)) {
            return Optional.empty();
        }
        // 2) 서명이 맞은 뒤에야 만료 시각을 읽음
        if (payload.length < EXPIRY_BYTES) {
            return Optional.empty();
        }
        long expiresAt = ByteBuffer.wrap(payload, 0, EXPIRY_BYTES).getLong();
        if (now.getEpochSecond() >= expiresAt) {
            return Optional.empty();
        }
        return Optional.of(Arrays.copyOfRange(payload, EXPIRY_BYTES, payload.length));
    }

    private static byte[] hmac(SecretKey key, byte[] data) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256을 사용할 수 없습니다", e);
        }
    }

}
