package com.ragdesk.platform.global.external.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClient;

// #13 포트원 게이트웨이의 프로필과 필수 설정 조건 검증
class PortOnePaymentConfigurationTest {

    private static final String WEBHOOK_SECRET =
        "whsec_bXlib3QtdGVzdC13ZWJob29rLXNlY3JldC0xMjM0NTY3";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withBean(Clock.class, Clock::systemUTC)
        .withUserConfiguration(PortOnePaymentConfiguration.class, FakePaymentGateway.class);

    @Test
    void prod에서_필수_설정이_있으면_포트원_게이트웨이를_등록한다() {
        configuredRunner()
            .withInitializer(context -> context.getEnvironment().setActiveProfiles("prod"))
            .run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context).hasSingleBean(PaymentGateway.class);
                assertThat(context.getBean(PaymentGateway.class))
                    .isInstanceOf(PortOnePaymentGateway.class);
            });
    }

    @Test
    void prod에서_키가_비어_있어도_설정을_로드하고_게이트웨이는_등록하지_않는다() {
        runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("prod"))
            .withPropertyValues("PORTONE_API_SECRET=", "PORTONE_WEBHOOK_SECRET=")
            .run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context.getBean("portOneRestClient")).isInstanceOf(RestClient.class);
                assertThat(context).doesNotHaveBean(PaymentGateway.class);
            });
    }

    @Test
    void prod에서_웹훅_시크릿만_누락돼도_게이트웨이를_등록하지_않는다() {
        runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("prod"))
            .withPropertyValues(
                "PORTONE_STORE_ID=test-store",
                "PORTONE_API_SECRET=test-api-secret",
                "PORTONE_WEBHOOK_SECRET="
            )
            .run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context).doesNotHaveBean(PaymentGateway.class);
            });
    }

    @Test
    void local과_test에서는_Fake_게이트웨이를_유지한다() {
        for (String profile : new String[]{"local", "test"}) {
            configuredRunner()
                .withInitializer(context -> context.getEnvironment().setActiveProfiles(profile))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean("portOneRestClient");
                    assertThat(context).hasSingleBean(PaymentGateway.class);
                    assertThat(context.getBean(PaymentGateway.class))
                        .isInstanceOf(FakePaymentGateway.class);
                });
        }
    }

    private ApplicationContextRunner configuredRunner() {
        return runner.withPropertyValues(
            "PORTONE_STORE_ID=test-store",
            "PORTONE_API_SECRET=test-api-secret",
            "PORTONE_WEBHOOK_SECRET=" + WEBHOOK_SECRET
        );
    }
}
