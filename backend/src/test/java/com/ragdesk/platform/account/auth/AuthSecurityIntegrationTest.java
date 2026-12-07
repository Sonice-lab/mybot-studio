package com.ragdesk.platform.account.auth;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.MemberAuthSession;
import com.ragdesk.platform.account.repository.MemberAuthSessionRepository;
import com.ragdesk.platform.account.repository.MemberRepository;
import com.ragdesk.platform.global.auth.Role;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
        Cookie xsrf = csrfCookie();

        mockMvc.perform(post("/api/v1/auth/refresh").cookie(refresh, xsrf).header("X-XSRF-TOKEN", xsrf.getValue()))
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

    @Test
    void firstGetIssuesCsrfCookieThatRefreshAccepts() throws Exception {
        // 프론트 첫 화면 재현: 쿠키 없이 GET /me → 401, 이 응답에 XSRF-TOKEN 쿠키가 실려 와야 함
        MvcResult first = mockMvc.perform(get("/api/v1/me"))
            .andExpect(status().isUnauthorized())
            .andReturn();
        Cookie xsrf = first.getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrf).as("첫 GET 응답의 XSRF-TOKEN 쿠키").isNotNull();
        assertThat(xsrf.isHttpOnly()).isFalse(); // 프론트 JS가 읽어야 함

        // 그 값을 헤더로 보내면 refresh 통과 (테스트용 csrf() 도우미 없이)
        long memberId = newMember("sec-test-bootstrap");
        Cookie refresh = new Cookie("rd_refresh", loginSessionService.start(memberId).refreshToken());
        mockMvc.perform(post("/api/v1/auth/refresh")
                .cookie(refresh, xsrf)
                .header("X-XSRF-TOKEN", xsrf.getValue()))
            .andExpect(status().isOk());
    }

    @Test
    void logoutWorksWithoutAccessTokenButRequiresCsrf() throws Exception {
        Cookie xsrf = csrfCookie();
        MvcResult result = mockMvc.perform(post("/api/v1/auth/logout").cookie(xsrf).header("X-XSRF-TOKEN", xsrf.getValue()))
            .andExpect(status().isNoContent())
            .andReturn();

        Cookie expired = result.getResponse().getCookie("rd_refresh");
        assertThat(expired).isNotNull();
        assertThat(expired.getMaxAge()).isZero();
        assertThat(expired.getPath()).isEqualTo("/api/v1/auth"); // 같은 Path여야 브라우저가 지움

        mockMvc.perform(post("/api/v1/auth/logout"))
            .andExpect(status().isForbidden());
    }

    // 실제 프론트처럼 첫 GET 응답에서 XSRF-TOKEN 쿠키를 받아 옴
    // csrf() 테스트 도우미를 쓰지 않는 이유: 도우미가 공유 필터의 CSRF 저장소를 세션 저장소로 바꿔 끼워,
    //   같은 스프링 컨텍스트를 쓰는 다른 테스트의 결과가 실행 순서에 따라 달라짐
    private Cookie csrfCookie() throws Exception {
        Cookie xsrf = mockMvc.perform(get("/api/v1/me")).andReturn().getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrf).as("첫 GET 응답의 XSRF-TOKEN 쿠키").isNotNull();
        return xsrf;
    }
}
