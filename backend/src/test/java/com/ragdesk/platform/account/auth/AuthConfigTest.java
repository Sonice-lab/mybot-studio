package com.ragdesk.platform.account.auth;

import com.ragdesk.platform.global.config.ClockConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;


class AuthConfigTest {

    // ApplicationContextRunner: 서버·DB 없이 작은 스프링 컨테이너만 띄워 설정을 시험
    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(AuthConfig.class, ClockConfig.class);

    @Test
    void yamlValuesAreBoundWithDurations() {
        runner.withPropertyValues(
                "app.auth.jwt-secret=" + AuthPropertiesTest.SECRET,
                "app.auth.jwt-issuer=ragdesk",
                "app.auth.access-token-ttl=30m",
                "app.auth.refresh-absolute-ttl=7d",
                "app.auth.cookie-secure=true")
            .run(context -> {
                AuthProperties p = context.getBean(AuthProperties.class);
                assertThat(p.accessTokenTtl()).isEqualTo(Duration.ofMinutes(30));   // "30m" 변환 확인
                assertThat(p.refreshAbsoluteTtl()).isEqualTo(Duration.ofDays(7));    // "7d" 변환 확인
            });
    }

    @Test
    void missingSecretStopsStartup() {
        runner.withPropertyValues("app.auth.jwt-issuer=ragdesk",
                "app.auth.access-token-ttl=30m", "app.auth.refresh-absolute-ttl=7d")
            .run(context -> assertThat(context).getFailure().hasRootCauseInstanceOf(IllegalStateException.class)); // AuthProperties 검증 실패여야 함
    }
}
