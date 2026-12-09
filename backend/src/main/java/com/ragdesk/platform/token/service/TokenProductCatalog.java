package com.ragdesk.platform.token.service;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

// 충전 상품 목록 (#28, BR-TOK-03 "500개/10,000원 임시 기준")
// ERD에 상품 테이블이 없어 코드 상수로 관리 → 기준이 바뀌면 이 파일만 수정
//
// 결제 모듈 계약: 충전 주문(API-04-03)은 화면이 보낸 금액을 믿지 말고 find(code)로 수량·금액을 꺼내 쓸 것
@Component
public class TokenProductCatalog {

    static final String CURRENCY = "KRW";

    private static final List<TokenProduct> PRODUCTS = List.of(
        new TokenProduct("TOKEN_500", 500, 10_000, CURRENCY)
    );

    public List<TokenProduct> all() {
        return PRODUCTS;
    }

    // 없는 코드 → 빈 값 (주문 쪽에서 400 처리)
    public Optional<TokenProduct> find(String code) {
        return PRODUCTS.stream().filter(p -> p.code().equals(code)).findFirst();
    }
}
