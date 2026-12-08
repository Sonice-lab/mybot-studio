package com.ragdesk.platform.account.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

// Refresh Token과 인증 세션 ID를 만들고 변환하는 도구 (DB·스프링 없음)
// 원문 Refresh Token은 쿠키로만 브라우저에 주고, DB에는 SHA-256 해시만 저장 (docs/erd.md member_auth_sessions)
// 세션 ID는 DB에 BINARY(16)으로, Access Token의 sid 클레임에는 base64url 문자열로 들어감
public final class RefreshTokenCodec {

    static final int TOKEN_BYTES = 32;      // 256비트
    static final int SESSION_ID_BYTES = 16; // 128비트, ERD session_id BINARY(16)

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private RefreshTokenCodec() {
    }

    // 새 Refresh Token 원문 (43글자). 쿠키에만 넣고 로그·DB에 남기지 않음
    public static String newToken() {
        return ENCODER.encodeToString(randomBytes(TOKEN_BYTES));
    }

    // DB 저장·조회용 해시 (32바이트)
    public static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            // 모든 자바 런타임은 SHA-256을 반드시 제공하므로 실제로는 일어나지 않음
            throw new IllegalStateException("SHA-256을 사용할 수 없습니다", e);
        }
    }

    // 새 로그인마다 만드는 인증 식별자 (16바이트)
    public static byte[] newSessionId() {
        return randomBytes(SESSION_ID_BYTES);
    }

    // DB의 16바이트 → JWT sid 클레임 문자열 (22글자)
    public static String encodeSessionId(byte[] sessionId) {
        requireLength(sessionId, SESSION_ID_BYTES);
        return ENCODER.encodeToString(sessionId);
    }

    // JWT sid 클레임 → 16바이트. 형식이 틀리면 IllegalArgumentException (위조·손상된 토큰은 거절)
    public static byte[] decodeSessionId(String encoded) {
        byte[] decoded = DECODER.decode(encoded);
        requireLength(decoded, SESSION_ID_BYTES);
        return decoded;
    }

    private static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    private static void requireLength(byte[] bytes, int length) {
        if (bytes == null || bytes.length != length) {
            throw new IllegalArgumentException("길이가 올바르지 않습니다");
        }
    }

}
