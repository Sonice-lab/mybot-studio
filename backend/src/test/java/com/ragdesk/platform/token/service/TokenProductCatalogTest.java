package com.ragdesk.platform.token.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.token.service.TokenProductProperties.Product;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class TokenProductCatalogTest {

    // 테스트 안에서 작은 Spring을 띄워 설정 읽기·검증을 확인
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(TokenProductCatalog.class);

    @Test
    void 설정값을_읽어_KRW_상품으로_만든다() {
        runner.withPropertyValues(
                "app.token.products[0].code=TOKEN_500",
                "app.token.products[0].quantity=500",
                "app.token.products[0].amount=10000")
            .run(context -> assertThat(context.getBean(TokenProductCatalog.class).find("TOKEN_500"))
                .contains(new TokenProduct("TOKEN_500", 500, 10_000, "KRW")));
    }

    @Test
    void 금액이_0이면_서버가_시작되지_않는다() {
        runner.withPropertyValues(
                "app.token.products[0].code=TOKEN_500",
                "app.token.products[0].quantity=500",
                "app.token.products[0].amount=0")
            .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void 상품_설정이_없으면_서버가_시작되지_않는다() {
        runner.run(context -> assertThat(context).hasFailed());
    }

    @Test
    void 상품_코드가_겹치면_만들_수_없다() {
        TokenProductProperties properties = new TokenProductProperties(List.of(
            new Product("TOKEN_500", 500, 10_000),
            new Product("TOKEN_500", 1000, 20_000)));

        assertThatThrownBy(() -> new TokenProductCatalog(properties))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 없는_코드는_빈_값() {
        TokenProductCatalog catalog = new TokenProductCatalog(
            new TokenProductProperties(List.of(new Product("TOKEN_500", 500, 10_000))));

        assertThat(catalog.find("TOKEN_999")).isEmpty();
        assertThat(catalog.find(null)).isEmpty();
    }

    @Test
    void 상품명은_수량에서_만든다() {
        assertThat(new TokenProduct("TOKEN_500", 500, 10_000, "KRW").productName()).isEqualTo("토큰 500개");
        assertThat(new TokenProduct("TOKEN_1000", 1000, 20_000, "KRW").productName()).isEqualTo("토큰 1,000개");
    }
}
