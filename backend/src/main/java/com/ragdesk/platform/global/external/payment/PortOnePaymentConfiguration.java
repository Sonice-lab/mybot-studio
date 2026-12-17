package com.ragdesk.platform.global.external.payment;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

// #13 포트원 V2 실연동에서 사용할 prod 전용 HTTP 클라이언트 설정
@Configuration(proxyBeanMethods = false)
@Profile("prod")
public class PortOnePaymentConfiguration {

    private static final String API_BASE_URL = "https://api.portone.io";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(60);

    @Bean
    RestClient portOneRestClient(@Value("${PORTONE_API_SECRET:}") String apiSecret) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(CONNECT_TIMEOUT);
        requestFactory.setReadTimeout(READ_TIMEOUT);

        RestClient.Builder builder = RestClient.builder()
            .baseUrl(API_BASE_URL)
            .requestFactory(requestFactory);

        if (!apiSecret.isBlank()) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "PortOne " + apiSecret);
        }

        return builder.build();
    }

    // #13 필수 설정이 준비된 prod 환경에서만 #38이 사용할 게이트웨이를 등록한다.
    @Bean
    @Profile("!local & !test")
    @Conditional(PortOneGatewayConfigured.class)
    PortOnePaymentGateway portOnePaymentGateway(
        @Qualifier("portOneRestClient") RestClient restClient,
        @Value("${PORTONE_STORE_ID}") String storeId,
        @Value("${PORTONE_WEBHOOK_SECRET}") String webhookSecret,
        Clock clock
    ) {
        return new PortOnePaymentGateway(
            restClient, storeId, new PortOneWebhookVerifier(webhookSecret, clock)
        );
    }

    static class PortOneGatewayConfigured implements Condition {

        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            var environment = context.getEnvironment();
            return StringUtils.hasText(environment.getProperty("PORTONE_STORE_ID"))
                && StringUtils.hasText(environment.getProperty("PORTONE_API_SECRET"))
                && StringUtils.hasText(environment.getProperty("PORTONE_WEBHOOK_SECRET"));
        }
    }
}
