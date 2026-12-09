package com.ragdesk.platform.chatbot.widget;

// 위젯 토큰 검증 계약 (#30) — 부르는 곳: #49 방문자 질문 API (API-06-14)
// 토큰은 API-06-13 세션 발급에서 나간 10분짜리 위젯 토큰 (관리 API JWT와 별개)
//
// 실패하면 BusinessException을 던지므로 부르는 쪽은 반환값만 쓰면 됨
//   - 헤더 없음·형식 오류·위조·경로 publicId와 불일치 → UNAUTHENTICATED (401)
//   - 만료                                         → WIDGET_TOKEN_EXPIRED (401)
//   - 발급 뒤 허용 도메인에서 빠진 사이트           → ORIGIN_NOT_ALLOWED (403)
//   (오류 코드: CommonErrorCode.UNAUTHENTICATED, WidgetErrorCode.WIDGET_TOKEN_EXPIRED·ORIGIN_NOT_ALLOWED)
//
// 운영 가능 상태(승인·수동 비활성·환불 차단)는 여기서 검사하지 않음 → #49가 잠금 아래에서 재검증
public interface WidgetTokenVerifier {

    // authorizationHeader: 요청의 Authorization 헤더 값 그대로 (null 가능, "Bearer " 떼기는 여기서 함)
    WidgetSession verify(String publicId, String authorizationHeader);

    // botId: 토큰이 발급된 챗봇, tokenId: 빈도 제한 키 (원본 토큰 문자열 대신 사용)
    record WidgetSession(long botId, String tokenId) {}
}
