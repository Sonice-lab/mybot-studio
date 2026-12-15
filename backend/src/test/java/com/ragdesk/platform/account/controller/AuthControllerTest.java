package com.ragdesk.platform.account.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Optional;


import com.ragdesk.platform.account.auth.*;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.ResponseCookie;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import com.ragdesk.platform.account.auth.AccessTokenIssuer.IssuedAccessToken;

// 보안 필터 없이 컨트롤러만 확인 (permitAll·CSRF 규칙은 SecurityConfig 교체 커밋에서 테스트)
@WebMvcTest(AuthController.class)
@AutoConfigureMockMvc(addFilters = false)
class AuthControllerTest {

    @Autowired MockMvc mockMvc;
    @MockitoBean TokenRefreshService tokenRefreshService;
    @MockitoBean RefreshCookies refreshCookies;
    @MockitoBean LoginSessionService loginSessionService;

    @Test
    void returnsAccessTokenWithNoStoreAndRotatedCookie() throws Exception {
        Instant expiry = Instant.parse("2026-12-22T00:00:00Z");
        when(refreshCookies.read(any())).thenReturn(Optional.of("refresh-token"));
        when(tokenRefreshService.refresh("refresh-token")).thenReturn(new RefreshResult(
            new IssuedAccessToken("access", 1800), new LoginSession("new-refresh", expiry)));
        when(refreshCookies.create("new-refresh", expiry))
            .thenReturn(ResponseCookie.from("rd_refresh", "new-refresh").path("/api/v1/auth").build());

        mockMvc.perform(post("/api/v1/auth/refresh"))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("rd_refresh=new-refresh")))
            .andExpect(jsonPath("$.data.accessToken").value("access"))
            .andExpect(jsonPath("$.data.expiresIn").value(1800));
    }

    @Test
    void missingCookieIsUnauthenticated() throws Exception {
        when(refreshCookies.read(any())).thenReturn(Optional.empty());

        mockMvc.perform(post("/api/v1/auth/refresh"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void logoutExpiresRefreshCookieWithNoContent() throws Exception {
        when(refreshCookies.expire())
            .thenReturn(ResponseCookie.from("rd_refresh", "").path("/api/v1/auth").maxAge(0).build());

        mockMvc.perform(post("/api/v1/auth/logout"))
            .andExpect(status().isNoContent())
            .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("Max-Age=0")));
    }

    @Test
    void logoutWithCookieRevokesSessionAndExpiresCookie() throws Exception {
        when(refreshCookies.read(any())).thenReturn(Optional.of("refresh-token"));
        when(refreshCookies.expire())
            .thenReturn(ResponseCookie.from("rd_refresh", "").path("/api/v1/auth").maxAge(0).build());

        mockMvc.perform(post("/api/v1/auth/logout"))
            .andExpect(status().isNoContent())
            .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("Max-Age=0")));

        verify(loginSessionService).logout("refresh-token");
    }
}
