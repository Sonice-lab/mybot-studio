package com.ragdesk.platform.token.service;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

// 충전 상품 목록 (#28, BR-TOK-03 "500개/10,000원 임시 기준")
// 가격·수량은 application.yml의 app.token.products에서 읽음 (상세설계 부록 PAY-D08)
// → 기준이 바뀌면 코드가 아니라 설정만 수정. 이미 만든 주문은 주문에 저장된 금액을 그대로 씀
//
// 결제 모듈 계약: 충전 주문(API-04-03)은 화면이 보낸 금액을 믿지 말고 find(code)로 수량·금액을 꺼내 쓸 것
@Component
@EnableConfigurationProperties(TokenProductProperties.class)
public class TokenProductCatalog {

    static final String CURRENCY = "KRW";

    private final List<TokenProduct> products;

    public TokenProductCatalog(TokenProductProperties properties) {
        this.products = properties.products().stream()
            .map(p -> new TokenProduct(p.code(), p.quantity(), p.amount(), CURRENCY))
            .toList();
        // 같은 코드가 두 개면 find가 어느 쪽을 줄지 모호 → 서버 시작 단계에서 막음
        long distinctCodes = products.stream().map(TokenProduct::code).distinct().count();
        if (distinctCodes != products.size()) {
            throw new IllegalStateException("app.token.products에 같은 상품 코드가 있습니다");
        }
    }

    public List<TokenProduct> all() {
        return products;
    }

    // 없는 코드 → 빈 값 (주문 쪽에서 400 처리)
    public Optional<TokenProduct> find(String code) {
        return products.stream().filter(p -> p.code().equals(code)).findFirst();
    }
}
