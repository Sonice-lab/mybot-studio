package com.ragdesk.platform.account.dto;


import com.ragdesk.platform.account.auth.AccessTokenIssuer;

// API-02-10 응답 data: {"accessToken":"…","expiresIn":1800} (expiresIn 초 단위)
// 내부 IssuedAccessToken을 그대로 내보내지 않음: API 모양과 내부 구조를 분리
public record AccessTokenResponse(String accessToken, long expiresIn) {

    public static AccessTokenResponse of(AccessTokenIssuer.IssuedAccessToken token) {
        return new AccessTokenResponse(token.accessToken(), token.expiresIn());
    }

}
