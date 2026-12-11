package com.ragdesk.platform.global.error;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.config.SecurityConfig;
import com.ragdesk.platform.global.response.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

// 공통 응답·오류 형식과 개발용 가짜 로그인이 함께 동작하는지 확인 (DB 없이 웹 계층만)
@WebMvcTest(GlobalExceptionHandlerTest.TestController.class)
@Import({SecurityConfig.class, GlobalExceptionHandlerTest.TestController.class})
@ActiveProfiles("test")
class GlobalExceptionHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void notLoggedInReturns401InCommonFormat() throws Exception {
        mockMvc.perform(get("/test/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.fieldErrors").doesNotExist())
                .andExpect(jsonPath("$.message").value("로그인이 필요합니다."))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(header().exists(RequestIdFilter.HEADER));
    }

    @Test
    void devLoginGivesCurrentUserAndRole() throws Exception {
        mockMvc.perform(get("/test/me").header("X-Dev-User-Id", "7").header("X-Dev-Role", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("7"))
                .andExpect(jsonPath("$.data.role").value("ADMIN"));
    }

    @Test
    void devLoginDefaultsToClient() throws Exception {
        mockMvc.perform(get("/test/me").header("X-Dev-User-Id", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("CLIENT"));
    }

    @Test
    void invalidDevLoginHeaderIsTreatedAsNotLoggedIn() throws Exception {
        mockMvc.perform(get("/test/me").header("X-Dev-User-Id", "abc"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/test/me").header("X-Dev-User-Id", "1").header("X-Dev-Role", "OPERATOR"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void adminOnlyPathRejectsClientWith403() throws Exception {
        mockMvc.perform(get("/test/admin-only").header("X-Dev-User-Id", "1").header("X-Dev-Role", "CLIENT"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void businessExceptionUsesItsErrorCode() throws Exception {
        mockMvc.perform(get("/test/business").header("X-Dev-User-Id", "1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    @Test
    void validationFailureReturns400WithField() throws Exception {
        mockMvc.perform(post("/test/valid").with(csrf()).header("X-Dev-User-Id", "1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("name"))
                .andExpect(jsonPath("$.fieldErrors[0].message").isNotEmpty());
    }

    @Test
    void missingCsrfTokenReturns403InCommonFormat() throws Exception {
        mockMvc.perform(post("/test/valid").header("X-Dev-User-Id", "1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"a\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void unknownPathReturns404() throws Exception {
        mockMvc.perform(get("/test/nothing-here").header("X-Dev-User-Id", "1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void tooLargeUploadReturns413() throws Exception {
        mockMvc.perform(get("/test/too-large").header("X-Dev-User-Id", "1"))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));
    }

    @Test
    void unexpectedErrorHidesInternalMessage() throws Exception {
        mockMvc.perform(get("/test/boom").header("X-Dev-User-Id", "1"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("일시적인 오류가 발생했습니다."));
    }

    @RestController
    static class TestController {

        record MeResponse(String id, Role role) {
        }

        record NameRequest(@NotBlank String name) {
        }

        @GetMapping("/test/me")
        ApiResponse<MeResponse> me(@AuthenticationPrincipal LoginUser loginUser) {
            return ApiResponse.of(new MeResponse(String.valueOf(loginUser.id()), loginUser.role()));
        }

        @GetMapping("/test/admin-only")
        ApiResponse<String> adminOnly(@AuthenticationPrincipal LoginUser loginUser) {
            if (loginUser.role() != Role.ADMIN) {
                throw new org.springframework.security.access.AccessDeniedException("운영자(ADMIN) 전용");
            }
            return ApiResponse.of("ok");
        }

        @GetMapping("/test/business")
        ApiResponse<String> business() {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        @PostMapping("/test/valid")
        ApiResponse<String> valid(@Valid @RequestBody NameRequest request) {
            return ApiResponse.of(request.name());
        }

        @GetMapping("/test/too-large")
        ApiResponse<String> tooLarge() {
            throw new org.springframework.web.multipart.MaxUploadSizeExceededException(20L * 1024 * 1024);
        }

        @GetMapping("/test/boom")
        ApiResponse<String> boom() {
            throw new IllegalStateException("DB 비밀번호가 틀렸습니다");
        }

    }

}
