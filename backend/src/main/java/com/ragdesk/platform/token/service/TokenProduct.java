package com.ragdesk.platform.token.service;

// 충전 상품 (API-04-02 products 항목). amount: 원 단위 정수 (KRW는 소수 없음)
public record TokenProduct(String code, int quantity, long amount, String currency) {}
