package com.ragdesk.platform.account.auth;

// 로그인 세션이 무효화됨 (#66 → #143): 새 로그인으로 이전 세션이 교체되었거나, 로그아웃으로 폐기됨
// - sessionId는 Access Token의 sid 클레임과 같은 문자열(base64url) → STOMP 쪽이 연결마다 기억한 sid와 바로 비교
// - 세션 변경과 같은 트랜잭션 안에서 발행됨 → 받는 쪽은 @TransactionalEventListener(AFTER_COMMIT)로 받아야
//   롤백된 변경에 반응하지 않음 (상세설계 부록: DB 커밋 후 해당 sid의 STOMP 연결 종료)
public record LoginSessionInvalidatedEvent(long memberId, String sessionId) {

    static LoginSessionInvalidatedEvent of(long memberId, byte[] sessionId) {
        return new LoginSessionInvalidatedEvent(memberId, RefreshTokenCodec.encodeSessionId(sessionId));
    }

}
