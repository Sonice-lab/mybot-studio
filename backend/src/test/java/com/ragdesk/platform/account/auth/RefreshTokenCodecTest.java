package com.ragdesk.platform.account.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class RefreshTokenCodecTest {

    @Test
    void newTokenIs43UrlSafeCharsAndDiffersEachTime() {
        String a = RefreshTokenCodec.newToken();
        String b = RefreshTokenCodec.newToken();

        assertThat(a).hasSize(43).matches("[A-Za-z0-9_-]+"); // 쿠키·URL에 안전한 문자만
        assertThat(a).isNotEqualTo(b);
    }

    @Test
    void hashIs32BytesAndSameForSameToken() {
        String token = RefreshTokenCodec.newToken();

        assertThat(RefreshTokenCodec.hash(token)).hasSize(32)  // ERD BINARY(32)
            .isEqualTo(RefreshTokenCodec.hash(token));     // 같은 토큰 → 같은 해시 (조회 가능)
        assertThat(RefreshTokenCodec.hash(token))
            .isNotEqualTo(RefreshTokenCodec.hash(RefreshTokenCodec.newToken()));
    }

    @Test
    void sessionIdRoundTripsThroughJwtClaim() {
        byte[] sessionId = RefreshTokenCodec.newSessionId();

        String claim = RefreshTokenCodec.encodeSessionId(sessionId);

        assertThat(sessionId).hasSize(16); // ERD BINARY(16)
        assertThat(claim).hasSize(22);
        assertThat(RefreshTokenCodec.decodeSessionId(claim)).isEqualTo(sessionId);
    }

    @Test
    void decodeRejectsTamperedSessionId() {
        // base64url로는 읽히지만 3바이트라 길이 검사에서 거절
        assertThatThrownBy(() -> RefreshTokenCodec.decodeSessionId("short"))
            .isInstanceOf(IllegalArgumentException.class);
        // base64url에 없는 문자라 디코더에서 거절
        assertThatThrownBy(() -> RefreshTokenCodec.decodeSessionId("!!!!!!!!!!!!!!!!!!!!!!"))
            .isInstanceOf(IllegalArgumentException.class);
    }

}
