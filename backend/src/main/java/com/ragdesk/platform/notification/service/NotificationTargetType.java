package com.ragdesk.platform.notification.service;

// 알림이 가리키는 대상의 종류. DB notifications.target_type 컬럼(VARCHAR 32)에 이름 그대로 저장됨
// P1 "알림 클릭 시 관련 화면 이동"(#84)에서 이동할 화면을 정하는 데 씀
public enum NotificationTargetType {

    PRODUCTION_JOB,   // 제작 작업 (신청·자료·생성·테스트 관련 알림)
    QUOTE,            // 견적
    PAYMENT,          // 결제
    BOT,              // 챗봇 (제작 완료)
    REFUND_REQUEST    // 환불 요청

}
