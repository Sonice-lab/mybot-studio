package com.ragdesk.platform.global.external.payment;

import java.util.Map;
import java.util.OptionalLong;

// 결제사(PG, 포트원 V2) 호출 약속. 키: PORTONE_STORE_ID, PORTONE_API_SECRET, PORTONE_WEBHOOK_SECRET
// 금액은 원 단위 정수(long). 브라우저 결제 성공 화면·웹훅만 믿지 않고 getPayment로 서버에서 다시 확인함
// 외부 호출이라 DB 락 밖에서 부르고, 응답이 없거나 애매하면 PENDING으로 받아 대조함 (docs/architecture.md 6.1)
// 수동 승인(confirm)·부분 환불 지원은 기술 검증 대상(C-05~07): 검증 결과에 따라 메서드 모양이 바뀔 수 있음
public interface PaymentGateway {

    // PG에 기록된 결제 상태를 조회 (콜백·웹훅을 받은 뒤 서버 검증용)
    PgPayment getPayment(String paymentId);

    // 수동 승인: 서버가 주문 유효성을 확정·기록한 뒤 호출. amount는 PG가 금액 일치를 확인하도록 함께 보냄
    PgPayment confirm(String paymentId, long amount, String paymentToken);

    // 환불(전액 또는 부분). 같은 결제에 미확정 환불이 있으면 호출하지 않음 (호출하는 쪽 책임)
    PgRefund refund(String paymentId, long amount, String reason);

    // 웹훅 원문과 헤더로 서명 검증. false면 웹훅을 처리하지 않음
    boolean verifyWebhook(String rawBody, Map<String, String> headers);
    // 환불 대조 (#69, 계약: 이수현): PG에 기록된 이 결제의 성공한 취소(환불) 누적 금액
    // 취소 내역이 없으면 0, 조회 실패·결과가 애매하면(진행 중인 취소 등) 비어 있음 → 호출하는 쪽은 판단을 미룸
    OptionalLong getCancelledAmount(String paymentId);

}
