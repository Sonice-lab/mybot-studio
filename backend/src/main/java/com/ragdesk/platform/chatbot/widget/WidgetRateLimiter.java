package com.ragdesk.platform.chatbot.widget;

// 위젯 질문 빈도 제한 계약 (#30) — 부르는 곳: #49 방문자 질문 API (API-06-14)
// 한도: 위젯 토큰당 10회/분, IP당 30회/분 (API 명세 8장)
// 호출 순서: 토큰 검증 → 도메인 → 입력 → 운영 상태 → 이 검사 (상세설계 9장)
//
// 1차: 단일 인스턴스 전제, 메모리에서 셈 (서버 재시작 시 초기화)
public interface WidgetRateLimiter {

    // 허용되면 아무것도 하지 않음. 초과 → RATE_LIMITED (429)
    // tokenId: WidgetTokenVerifier.verify 결과의 tokenId
    // clientIp: request.getRemoteAddr() (prod는 forward-headers-strategy로 실제 방문자 IP)
    void checkQuestion(String tokenId, String clientIp);
}
