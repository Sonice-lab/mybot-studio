package com.ragdesk.platform.account.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

class LoginHandlersTest {

    private static final String ISSUER = "https://accounts.google.com";
    private static final Instant EXPIRY = Instant.parse("2026-12-14T03:00:00Z");

    private final GoogleIdentityService identityService = mock(GoogleIdentityService.class);
    private final LoginSessionService loginSessionService = mock(LoginSessionService.class);
    private final RefreshCookies refreshCookies = mock(RefreshCookies.class);
    private final LoginSuccessHandler successHandler =
        new LoginSuccessHandler(identityService, loginSessionService, refreshCookies);

    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @Test
    void successStartsSessionSetsCookieAndGoesToLoginPage() throws Exception {
        GoogleIdentity expected = new GoogleIdentity(ISSUER, "sub-1", "user@example.com", true);
        when(identityService.resolveMemberId(expected)).thenReturn(7L);
        when(loginSessionService.start(7L)).thenReturn(new LoginSession("refresh-token", EXPIRY));
        when(refreshCookies.create("refresh-token", EXPIRY))
            .thenReturn(ResponseCookie.from("rd_refresh", "refresh-token").build());

        successHandler.onAuthenticationSuccess(request, response, googleLogin(true));

        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).startsWith("rd_refresh=refresh-token");
        assertThat(response.getRedirectedUrl()).isEqualTo("/login");
    }

    @Test
    void blockedMemberGetsNoSessionAndCookieIsCleared() throws Exception {
        when(identityService.resolveMemberId(new GoogleIdentity(ISSUER, "sub-1", "user@example.com", true)))
            .thenThrow(new LoginRejectedException(LoginRejectedException.Reason.ACCOUNT_BLOCKED));
        when(refreshCookies.expire()).thenReturn(ResponseCookie.from("rd_refresh", "").maxAge(0).build());

        successHandler.onAuthenticationSuccess(request, response, googleLogin(true));

        verify(loginSessionService, never()).start(anyLong());
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");
        assertThat(response.getRedirectedUrl()).isEqualTo("/login?error=blocked");
    }

    @Test
    void missingEmailVerifiedClaimIsTreatedAsUnverified() throws Exception {
        GoogleIdentity unverified = new GoogleIdentity(ISSUER, "sub-1", "user@example.com", false);
        when(identityService.resolveMemberId(unverified))
            .thenThrow(new LoginRejectedException(LoginRejectedException.Reason.EMAIL_NOT_VERIFIED));
        when(refreshCookies.expire()).thenReturn(ResponseCookie.from("rd_refresh", "").maxAge(0).build());

        successHandler.onAuthenticationSuccess(request, response, googleLogin(null));

        assertThat(response.getRedirectedUrl()).isEqualTo("/login?error=email");
    }

    @Test
    void oauthFailureGoesToLoginWithGenericError() throws Exception {
        new LoginFailureHandler().onAuthenticationFailure(request, response,
            new OAuth2AuthenticationException("access_denied"));

        assertThat(response.getRedirectedUrl()).isEqualTo("/login?error=failed");
    }

    // emailVerified: true/false/null(클레임 없음)
    private OAuth2AuthenticationToken googleLogin(Boolean emailVerified) {
        OidcIdToken.Builder token = OidcIdToken.withTokenValue("id-token")
            .issuer(ISSUER)
            .subject("sub-1")
            .claim("email", "user@example.com")
            .issuedAt(Instant.parse("2026-12-07T03:00:00Z"))
            .expiresAt(Instant.parse("2026-12-07T04:00:00Z"));
        if (emailVerified != null) {
            token.claim("email_verified", emailVerified);
        }
        List<SimpleGrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("OIDC_USER"));
        return new OAuth2AuthenticationToken(new DefaultOidcUser(authorities, token.build()), authorities, "google");
    }

}
