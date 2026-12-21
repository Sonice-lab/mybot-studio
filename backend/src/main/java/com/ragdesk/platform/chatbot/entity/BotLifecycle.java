package com.ragdesk.platform.chatbot.entity;

public enum BotLifecycle {
    PROVISIONING,  // 승인 전 후보 — 제작 신청 때 생성, 고객 목록에 안보임
    ISSUED,        // 최초 승인 완료 — 설치 코드 발급, 운영 가능
    REVOKED,       // 최초 환불 완료 — 종료
    WITHDRAWN      // 회원 탈퇴 완료 — 종료. 다시 켤 수 없음 (#70)
    }
