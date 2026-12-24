package com.ragdesk.platform.account.controller;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

import com.ragdesk.platform.account.dto.MemberView;
import com.ragdesk.platform.account.dto.ProfileRequest;
import com.ragdesk.platform.account.entity.MemberStatus;
import com.ragdesk.platform.account.service.ProfileService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.config.SecurityConfig;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

// HTTP 입구만 확인: 로그인·CSRF·입력 검증·응답 형식. 업무 규칙은 ProfileServiceTest(실제 DB)에서
@WebMvcTest(MeController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class MeControllerTest {

    // 2^53보다 큰 ID: 숫자로 보내면 브라우저에서 끝자리가 바뀜 → 문자열로 나가는지 확인
    private static final MemberView VIEW = new MemberView("9007199254740993", Role.CLIENT, MemberStatus.ACTIVE,
        "c@example.com", "테스트고객", "010-1234-5678", "12");
    private static final String VALID_BODY =
        "{\"email\":\"c@example.com\",\"name\":\"테스트고객\",\"phone\":\"010-1234-5678\"}";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProfileService profileService;

    @Test
    void meRequiresLogin() throws Exception {
        mockMvc.perform(get("/api/v1/me"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void meReturnsIdsAsStrings() throws Exception {
        given(profileService.getMe(any())).willReturn(VIEW);

        mockMvc.perform(get("/api/v1/me").header("X-Dev-User-Id", "7"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.id").value("9007199254740993"))
            .andExpect(jsonPath("$.data.workspaceId").value("12"))
            .andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    @Test
    void profileWithoutCsrfIsForbidden() throws Exception {
        mockMvc.perform(put("/api/v1/me/profile").header("X-Dev-User-Id", "7")
                .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
            .andExpect(status().isForbidden());
        verifyNoInteractions(profileService);
    }

    @Test
    void invalidProfileReturns400WithFieldErrors() throws Exception {
        String body = "{\"email\":\"not-an-email\",\"name\":\" \",\"phone\":\"12345\"}";

        mockMvc.perform(put("/api/v1/me/profile").with(csrf()).header("X-Dev-User-Id", "7")
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.fieldErrors[*].field", containsInAnyOrder("email", "name", "phone")));
        verifyNoInteractions(profileService); // 검증 실패면 서비스까지 가지 않음
    }

    @Test
    void validProfilePassesLoginUserFromRequestNotBody() throws Exception {
        given(profileService.completeProfile(any(), any())).willReturn(VIEW);

        mockMvc.perform(put("/api/v1/me/profile").with(csrf()).header("X-Dev-User-Id", "7")
                .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.workspaceId").value("12"));
        verify(profileService).completeProfile(eq(new LoginUser(7L, Role.CLIENT)), any());
    }

    @Test
    void serviceRuleErrorUsesCommonFormat() throws Exception {
        given(profileService.completeProfile(any(), any()))
            .willThrow(new BusinessException(CommonErrorCode.FORBIDDEN));

        mockMvc.perform(put("/api/v1/me/profile").with(csrf())
                .header("X-Dev-User-Id", "8").header("X-Dev-Role", "ADMIN")
                .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void patchProfileWithoutCsrfIsForbidden() throws Exception {
        mockMvc.perform(patch("/api/v1/me/profile").header("X-Dev-User-Id", "7")
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"새이름\"}"))
            .andExpect(status().isForbidden());
        verifyNoInteractions(profileService);
    }

    @Test
    void patchProfileChecksOnlySentFields() throws Exception {
        // email은 안 보냄 → 검사 대상 아님. 보낸 name(공백만)·phone(형식 오류)만 400
        String body = "{\"name\":\" \",\"phone\":\"12345\"}";

        mockMvc.perform(patch("/api/v1/me/profile").with(csrf()).header("X-Dev-User-Id", "7")
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.fieldErrors[*].field", containsInAnyOrder("name", "phone")));
        verifyNoInteractions(profileService);
    }

    @Test
    void invalidPhoneShowsGuideMessageInsteadOfPattern() throws Exception {
        // 정규식이 담긴 기본 문구 대신 안내 문구 (PUT·PATCH 모두)
        String putBody = "{\"email\":\"c@example.com\",\"name\":\"테스트고객\",\"phone\":\"12345\"}";
        mockMvc.perform(put("/api/v1/me/profile").with(csrf()).header("X-Dev-User-Id", "7")
                .contentType(MediaType.APPLICATION_JSON).content(putBody))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.fieldErrors[?(@.field == 'phone')].message", contains(ProfileRequest.PHONE_MESSAGE)));

        mockMvc.perform(patch("/api/v1/me/profile").with(csrf()).header("X-Dev-User-Id", "7")
                .contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"12345\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.fieldErrors[?(@.field == 'phone')].message", contains(ProfileRequest.PHONE_MESSAGE)));
        verifyNoInteractions(profileService);
    }

    @Test
    void patchProfileWithOnlyNamePassesLoginUser() throws Exception {
        given(profileService.updateProfile(any(), any())).willReturn(VIEW);

        mockMvc.perform(patch("/api/v1/me/profile").with(csrf()).header("X-Dev-User-Id", "7")
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"새이름\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.name").value("테스트고객"));
        verify(profileService).updateProfile(eq(new LoginUser(7L, Role.CLIENT)), any());
    }

}
