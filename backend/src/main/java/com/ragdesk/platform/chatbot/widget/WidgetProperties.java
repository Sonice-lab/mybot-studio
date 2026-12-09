package com.ragdesk.platform.chatbot.widget;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

// 위젯 토큰 설정 (app.widget)
// tokenSecret: 관리 JWT와 같은 JWT_SECRET을 받되, 그대로 쓰지 않고 위젯 전용 키를 파생해서 씀 (WidgetTokenService)
@ConfigurationProperties("app.widget")
public record WidgetProperties(String tokenSecret, Duration tokenTtl) {

    static final int MIN_SECRET_BYTES = 32;

    // 값이 잘못되면 서버 시작 실패 (운영에서 늦게 발견되지 않게)
    public WidgetProperties {
        if (tokenSecret == null || tokenSecret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("app.widget.token-secret 이 없거나 32바이트보다 짧습니다.");
        }
        if (tokenTtl == null || tokenTtl.isZero() || tokenTtl.isNegative()) {
            throw new IllegalStateException("app.widget.token-ttl 은 0보다 커야 합니다.");
        }
    }

    // 로그에 비밀값이 찍히지 않게
    @Override
    public String toString() {
        return "WidgetProperties[tokenTtl=" + tokenTtl + ", tokenSecret=****]";
    }
}
