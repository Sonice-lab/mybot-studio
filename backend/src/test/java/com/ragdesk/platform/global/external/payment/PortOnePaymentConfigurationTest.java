package com.ragdesk.platform.global.external.payment;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClient;

// #13 포트원 HTTP 클라이언트의 프로필 범위와 키 미설정 시 설정 로딩 검증
class PortOnePaymentConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(PortOnePaymentConfiguration.class);

    @Test
    void prod에서는_API_시크릿이_비어_있어도_클라이언트_설정이_로드된다() {
        runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("prod"))
            .withPropertyValues("PORTONE_API_SECRET=")
            .run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context).hasBean("portOneRestClient");
                assertThat(context.getBean("portOneRestClient")).isInstanceOf(RestClient.class);
            });
    }

    @Test
    void local과_test에서는_포트원_HTTP_클라이언트가_등록되지_않는다() {
        for (String profile : new String[]{"local", "test"}) {
            runner.withInitializer(context -> context.getEnvironment().setActiveProfiles(profile))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean("portOneRestClient");
                });
        }
    }
}
