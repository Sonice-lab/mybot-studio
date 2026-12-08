package com.ragdesk.platform.account.auth;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;


class AuthPropertiesTest {

    static final String SECRET = "test-only-dummy-jwt-secret-0123456789abcdef";

    // 다른 테스트(커밋 5~7)에서도 재사용할 정상 설정
    static AuthProperties valid() {
        return new AuthProperties(SECRET, "ragdesk", Duration.ofMinutes(30), Duration.ofDays(7), true);
    }

    @Test
    void missingOrShortSecretFailsStartup() {
        assertThatThrownBy(() -> new AuthProperties("", "ragdesk", Duration.ofMinutes(30), Duration.ofDays(7), true))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AuthProperties("short", "ragdesk", Duration.ofMinutes(30), Duration.ofDays(7), true))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void zeroTtlFailsStartup() {
        assertThatThrownBy(() -> new AuthProperties(SECRET, "ragdesk", Duration.ZERO, Duration.ofDays(7), true))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void secretIsHiddenInToString() {
        assertThat(valid().toString()).doesNotContain(SECRET).contains("****");
    }
}
