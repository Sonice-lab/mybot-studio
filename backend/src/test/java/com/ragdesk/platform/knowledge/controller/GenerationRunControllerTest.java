package com.ragdesk.platform.knowledge.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.config.SecurityConfig;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.knowledge.dto.GenerationRunView;
import com.ragdesk.platform.knowledge.entity.GenerationRunStatus;
import com.ragdesk.platform.knowledge.service.GenerationService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

// 웹 계층만 확인 (주소·로그인·운영자 확인·응답 모양). 목록 규칙은 GenerationServiceTest
// 로그인은 개발용 헤더(X-Dev-User-Id, X-Dev-Role)로
@WebMvcTest(GenerationRunController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class GenerationRunControllerTest {

    private static final String URL = "/api/v1/production-jobs/100/generation-runs";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AccountService accountService;

    @MockitoBean
    private GenerationService generationService;

    private static MockHttpServletRequestBuilder as(String role, MockHttpServletRequestBuilder request) {
        return request.header("X-Dev-User-Id", "1").header("X-Dev-Role", role);
    }

    @Test
    void 로그인_안_하면_401() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
        verifyNoInteractions(generationService);
    }

    @Test
    void 고객이면_403이고_서비스를_부르지_않는다() throws Exception {
        willThrow(new BusinessException(CommonErrorCode.FORBIDDEN)).given(accountService).requireActiveAdmin(any());

        mockMvc.perform(as("CLIENT", get(URL)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(generationService);
    }

    @Test
    void 운영자가_조회하면_data_items로_감싸고_ID는_문자열() throws Exception {
        given(generationService.getRuns(eq(100L), eq("abc"))).willReturn(new CursorPage<>(List.of(
                new GenerationRunView("7", "3", GenerationRunStatus.FAILED,
                        Instant.parse("2026-12-10T04:00:00Z"), Instant.parse("2026-12-10T04:05:00Z"),
                        "INTERRUPTED_BY_RESTART")), "next"));

        mockMvc.perform(as("ADMIN", get(URL).param("cursor", "abc")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").value("7"))
                .andExpect(jsonPath("$.data.items[0].versionId").value("3"))
                .andExpect(jsonPath("$.data.items[0].status").value("FAILED"))
                .andExpect(jsonPath("$.data.items[0].finishedAt").exists())
                .andExpect(jsonPath("$.data.items[0].errorCode").value("INTERRUPTED_BY_RESTART"))
                .andExpect(jsonPath("$.data.nextCursor").value("next"));
    }

    @Test
    void 생성_재시도는_202와_대기_중인_실행() throws Exception {
        given(generationService.retryGeneration(any(), eq(100L))).willReturn(
                new GenerationRunView("8", "4", GenerationRunStatus.QUEUED, null, null, null));

        mockMvc.perform(as("ADMIN", post("/api/v1/production-jobs/100/generation-retry").with(csrf())))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.id").value("8"))
                .andExpect(jsonPath("$.data.status").value("QUEUED"));
    }

    @Test
    void 고객이면_재시도도_403이고_서비스를_부르지_않는다() throws Exception {
        willThrow(new BusinessException(CommonErrorCode.FORBIDDEN)).given(accountService).requireActiveAdmin(any());

        mockMvc.perform(as("CLIENT", post("/api/v1/production-jobs/100/generation-retry").with(csrf())))
                .andExpect(status().isForbidden());
        verifyNoInteractions(generationService);
    }
}
