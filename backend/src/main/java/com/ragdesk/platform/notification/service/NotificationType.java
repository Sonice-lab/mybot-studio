        package com.ragdesk.platform.notification.service;

// 알림 종류 — P0 핵심 알림 (docs/functional-spec.md F-NOT-001, docs/prd.md 3.10)
// DB notifications.type 컬럼(VARCHAR 64)에 이름 그대로 저장됨 → 이미 저장된 값의 이름은 바꾸지 않음
// P1 알림(지연 결제, 토큰 부족 등)은 해당 이슈에서 값을 추가함
public enum NotificationType {

    // 운영자 대상
    PRODUCTION_REQUESTED,   // 최초 제작 신청 (#33)
    SUBMISSION_COMPLETED,   // 자료 제출 완료 (#34)
    GENERATION_FAILED,      // 지식 생성 실패 (#42)
    AUTO_TEST_FAILED,       // 자동 테스트 미통과 (#45)
    REFUND_REQUESTED,       // 환불 신청 (#31)
    PAYMENT_RECEIVED,       // 제작 결제 완료 → 챗봇 생성 시작 (운영자용, 고객용 PAYMENT_COMPLETED와 분리)
    INSPECTION_READY,       // 자동 테스트 통과 → 검수 대기

    // 고객 대상
    SUBMISSION_REQUESTED,   // 자료 제출 요청 (#34)
    REVISION_REQUESTED,     // 자료 보완 요청 (#34)
    QUOTE_OFFERED,          // 견적 안내 (#37)
    PAYMENT_COMPLETED,      // 결제 완료 (#38)
    PRODUCTION_COMPLETED,   // 제작 완료 (#46)
    TOKEN_LOW,              // 토큰 10개 이하 진입 (#71, BR-TOK-04)
    TOKEN_EMPTY,            // 토큰 0개 도달 (#71, BR-TOK-04)
    REFUND_RESULT,          // 환불 결과 (#31)
    PRODUCTION_IMPOSSIBLE   // 제작 불가 판정·철회 안내 (#80)
}
