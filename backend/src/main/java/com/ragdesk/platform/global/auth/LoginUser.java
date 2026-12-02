package com.ragdesk.platform.global.auth;

// 현재 로그인한 사용자. 컨트롤러에서 @AuthenticationPrincipal LoginUser loginUser 로 꺼내 씁니다
// 권한 판단은 요청 body의 userId·role이 아니라 항상 이 값으로 합니다 (docs/security-policy.md 5장)
public record LoginUser(Long id, Role role) {
}
