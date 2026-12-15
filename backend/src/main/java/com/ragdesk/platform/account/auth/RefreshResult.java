package com.ragdesk.platform.account.auth;

import com.ragdesk.platform.account.auth.AccessTokenIssuer.IssuedAccessToken;

// /auth/refresh 결과 (#66): 응답 본문에 넣을 Access Token + Set-Cookie로 보낼 새 refresh 토큰
// 새 refresh 원문은 LoginSession 안에 둠 → LoginSession.toString이 원문을 가림
public record RefreshResult(IssuedAccessToken accessToken, LoginSession session) {
}
