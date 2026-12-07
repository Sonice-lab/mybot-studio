package com.ragdesk.platform.account.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import jakarta.servlet.http.Cookie;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.MemberAuthSession;
import com.ragdesk.platform.account.repository.MemberAuthSessionRepository;
import com.ragdesk.platform.account.repository.MemberRepository;
import com.ragdesk.platform.global.auth.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

// SecurityConfig + 로그인 모듈 + DB를 모두 띄워 HTTP 요청으로 확인
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class AuthSecurityIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired MemberRepository memberRepository;
    @Autowired MemberAuthSessionRepository sessionRepository;
    @Autowired LoginSessionService loginSessionService;
    @Autowired AccessTokenIssuer accessTokenIssuer;

    private final List<Long> createdMemberIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (Long id : createdMemberIds) {
            sessionRepository.deleteById(id);
            memberRepository.deleteById(id);
        }
    }

    @Test
    void apiWithoutTokenIsUnauthorizedInCommonFormat() throws Exception {
        mockMvc.perform(get("/api/v1/me"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void validAccessTokenReachesController() throws Exception {
        long memberId = newMember("sec-test-valid");
        loginSessionService.start(memberId);

        mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + accessTokenFor(memberId)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.id").value(String.valueOf(memberId)));
    }

    @Test
    void oldTokenIsRejectedAfterLoginElsewhere() throws Exception {
        long memberId = newMember("sec-test-relogin");
        loginSessionService.start(memberId);
        String oldToken = accessTokenFor(memberId);

        loginSessionService.start(memberId); // 다른 기기에서 다시 로그인 → sid 교체

        mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + oldToken))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void refreshIsOpenWithoutBearerButRequiresCsrf() throws Exception {
        long memberId = newMember("sec-test-refresh");
        Cookie refresh = new Cookie("rd_refresh", loginSessionService.start(memberId).refreshToken());

        mockMvc.perform(post("/api/v1/auth/refresh").cookie(refresh).with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.accessToken").isNotEmpty());

        mockMvc.perform(post("/api/v1/auth/refresh").cookie(refresh))
            .andExpect(status().isForbidden());
    }

    @Test
    void googleLoginStartRedirectsWithStateCookieAndNoServerSession() throws Exception {
        MvcResult result = mockMvc.perform(get("/oauth2/authorization/google"))
            .andExpect(status().is3xxRedirection())
            .andReturn();

        assertThat(result.getResponse().getRedirectedUrl()).startsWith("https://accounts.google.com/");
        assertThat(result.getResponse().getCookie("rd_oauth2_req")).isNotNull();
        assertThat(result.getRequest().getSession(false)).isNull();
    }

    private long newMember(String subject) {
        Member member = memberRepository.save(Member.newClient(
            "https://accounts.google.com", subject, subject + "@example.com", Instant.now()));
        createdMemberIds.add(member.getId());
        return member.getId();
    }

    private String accessTokenFor(long memberId) {
        MemberAuthSession session = sessionRepository.findById(memberId).orElseThrow();
        return accessTokenIssuer.issue(memberId, Role.CLIENT, session.getSessionId(), session.getExpiresAt())
            .accessToken();
    }

}
