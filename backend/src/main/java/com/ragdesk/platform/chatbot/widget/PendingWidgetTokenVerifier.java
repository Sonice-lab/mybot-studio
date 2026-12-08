package com.ragdesk.platform.chatbot.widget;

import org.springframework.stereotype.Component;

// WidgetTokenVerifier 구현 전 임시 빈 — #30 실제 구현으로 교체하며 이 파일은 삭제합니다
// 목적: #49가 main 코드에서 주입해도 애플리케이션이 기동되게 함
// 모든 호출을 실패시킴 (토큰 검증을 임시로 통과시키면 운영에 남았을 때 인증 없이 질문 가능)
// 테스트에서는 각자 src/test의 가짜 구현이나 @MockitoBean을 쓰세요
@Component
class PendingWidgetTokenVerifier implements WidgetTokenVerifier {

    static final String NOT_IMPLEMENTED =
        "WidgetTokenVerifier는 아직 구현 전입니다 (#30). 테스트에서는 가짜 구현을 사용하세요.";

    @Override
    public WidgetSession verify(String publicId, String authorizationHeader) {
        throw new UnsupportedOperationException(NOT_IMPLEMENTED);
    }
}
