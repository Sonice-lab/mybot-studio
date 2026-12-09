package com.ragdesk.platform.token.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TokenProductCatalogTest {

    private final TokenProductCatalog catalog = new TokenProductCatalog();

    @Test
    void basicProductFollowsTemporaryRule() {
        // BR-TOK-03: 500개 / 10,000원
        assertThat(catalog.find("TOKEN_500"))
            .contains(new TokenProduct("TOKEN_500", 500, 10_000, "KRW"));
    }

    @Test
    void unknownCodeIsEmpty() {
        assertThat(catalog.find("TOKEN_999")).isEmpty();
        assertThat(catalog.find(null)).isEmpty();
    }

    @Test
    void codesAreUniqueAndValuesPositive() {
        assertThat(catalog.all()).extracting(TokenProduct::code).doesNotHaveDuplicates();
        assertThat(catalog.all()).allSatisfy(p -> {
            assertThat(p.quantity()).isPositive();
            assertThat(p.amount()).isPositive();
        });
    }
}
