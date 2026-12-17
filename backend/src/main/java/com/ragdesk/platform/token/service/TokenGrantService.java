package com.ragdesk.platform.token.service;

// 토큰 지급 계약 (#28) — 부르는 곳: #46 최초 승인(기본 100개), #38 충전 결제 확정
// 상세설계 2장 token.grant, ERD 7.3 (grant_key: 기본은 챗봇 ID 기반, 충전은 결제 ID 기반)
//
// 호출 조건 (부르는 쪽이 지킬 것)
//   1) 부르는 쪽의 트랜잭션 안에서만 호출 (없으면 IllegalTransactionStateException)
//      → 승인·결제 확정과 지급이 함께 커밋되거나 함께 롤백됨 (상세설계 "원자 처리")
//   2) 호출 전에 해당 챗봇 행을 잠근 상태 (잠금 순서 bot → wallet → lot, 상세설계 16장)
//      → 같은 챗봇에 대한 동시 지급이 차례로 처리되어 중복 지급·지갑 중복 생성이 없음
//
// 지급 가능 여부(최초 승인 후, 환불 차단 아님 등)는 여기서 검사하지 않음
//   → 충전은 주문 생성(API-04-03)에서 검사. 결제가 끝난 뒤 지급을 거절하면 "결제됐는데 토큰 없음"이 되기 때문
//
// 지급 1건 = 지갑 잔액 증가 + 묶음(token_lots) 1행 + 원장 1행 → 지갑 available = 묶음 available 합계 (#67 테스트로 확인)
public interface TokenGrantService {

    // #46 최초 승인: 기본 토큰 100개, 챗봇당 한 번
    // 같은 챗봇으로 다시 호출하면 아무것도 하지 않음 (교체 승인 등 재승인 시 추가 지급 없음)
    // 지갑이 없으면 만듦
    void grantBasic(long botId);

    // #38 충전 결제 확정: 결제 1건당 한 번 (같은 paymentId로 다시 호출하면 아무것도 하지 않음)
    // quantity는 주문 생성 때 고정한 수량 스냅샷 (지금 설정값이 아님, #28 테스트 항목 "스냅샷")
    // quantity가 1 미만이면 IllegalArgumentException (부르는 쪽 버그)
    void grantPurchased(long botId, long paymentId, int quantity);

}
