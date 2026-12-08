package com.ragdesk.platform.account.auth;

// 구글 ID 토큰에서 꺼낸 값 (OidcUser → 이 record 변환은 로그인 성공 핸들러가 담당)
// subject: 구글 계정마다 바뀌지 않는 ID, 회원 식별은 issuer + subject (이메일은 바뀔 수 있음)
public record GoogleIdentity(String issuer, String subject, String email, boolean emailVerified) {
}
