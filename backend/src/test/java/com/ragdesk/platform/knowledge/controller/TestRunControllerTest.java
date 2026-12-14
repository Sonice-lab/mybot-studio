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
import com.ragdesk.platform.knowledge.dto.TestResultView;
import com.ragdesk.platform.knowledge.dto.TestRunView;
import com.ragdesk.platform.knowledge.entity.TestReasonCode;
import com.ragdesk.platform.knowledge.entity.TestRunStatus;
import com.ragdesk.platform.knowledge.service.AutoTestService;
import com.ragdesk.platform.knowledge.service.AutoTestTx.Started;
import com.ragdesk.platform.knowledge.service.TestRunQueryService;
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

// 웹 계층만 확인 (주소·로그인·운영자 확인·응답 모양·상태 코드). 흐름은 AutoTestServiceTest
@WebMvcTest(TestRunController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class TestRunControllerTest {

    @Autowired MockMvc mockMvc;
    @MockitoBean AccountService accountService;
    @MockitoBean TestRunQueryService testRunQueryService;
    @MockitoBean AutoTestService autoTestService;

    private static MockHttpServletRequestBuilder as(String role, MockHttpServletRequestBuilder request) {
        return request.header("X-Dev-User-Id", "1").header("X-Dev-Role", role);
    }

    private static TestRunView run(List<TestResultView> results) {
        return new TestRunView("7", "3", "5", TestRunStatus.SUCCEEDED, 0.8, true, 0.0, true,
                Instant.parse("2026-12-14T00:00:00Z"), results);
    }

    @Test
    void 로그인_안_하면_401() throws Exception {
        mockMvc.perform(get("/api/v1/production-jobs/100/test-runs")).andExpect(status().isUnauthorized());
        verifyNoInteractions(testRunQueryService);
    }

    @Test
    void 고객이면_403이고_재테스트를_부르지_않는다() throws Exception {
        willThrow(new BusinessException(CommonErrorCode.FORBIDDEN)).given(accountService).requireActiveAdmin(any());

        mockMvc.perform(as("CLIENT", post("/api/v1/production-jobs/100/test-runs").with(csrf())))
                .andExpect(status().isForbidden());
        verifyNoInteractions(autoTestService);
    }

    @Test
    void 목록은_data_items로_감싸고_ID는_문자열() throws Exception {
        given(testRunQueryService.list(eq(100L), eq(null))).willReturn(new CursorPage<>(List.of(run(null)), null));

        mockMvc.perform(as("ADMIN", get("/api/v1/production-jobs/100/test-runs")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").value("7"))
                .andExpect(jsonPath("$.data.items[0].settingId").value("5"))
                .andExpect(jsonPath("$.data.items[0].searchPassRate").value(0.8))
                .andExpect(jsonPath("$.data.items[0].passed").value(true));
    }

    @Test
    void 상세는_질문별_결과를_포함한다() throws Exception {
        given(testRunQueryService.detail(7L)).willReturn(run(List.of(new TestResultView(
                "10", true, TestReasonCode.EXPECTED_PAGE_MATCH, "기대 페이지를 찾았습니다.", List.of(3), List.of(3)))));

        mockMvc.perform(as("ADMIN", get("/api/v1/test-runs/7")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.results[0].questionId").value("10"))
                .andExpect(jsonPath("$.data.results[0].reasonCode").value("EXPECTED_PAGE_MATCH"))
                .andExpect(jsonPath("$.data.results[0].matchedPages[0]").value(3));
    }

    @Test
    void 재테스트는_202와_실행_번호() throws Exception {
        given(autoTestService.retest(any(), eq(100L))).willReturn(new Started(7L, 3L, 5L, List.of()));

        mockMvc.perform(as("ADMIN", post("/api/v1/production-jobs/100/test-runs").with(csrf())))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.runId").value("7"))
                .andExpect(jsonPath("$.data.status").value("RUNNING"));
    }

    @Test
    void 재테스트할_수_없으면_409() throws Exception {
        given(autoTestService.retest(any(), eq(100L))).willThrow(new BusinessException(CommonErrorCode.INVALID_STATE));

        mockMvc.perform(as("ADMIN", post("/api/v1/production-jobs/100/test-runs").with(csrf())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }
}
