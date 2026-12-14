package com.ragdesk.platform.knowledge.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.config.SecurityConfig;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.dto.InspectionAnswerView;
import com.ragdesk.platform.knowledge.dto.InspectionAnswerView.Source;
import com.ragdesk.platform.knowledge.service.InspectionService;
import com.ragdesk.platform.knowledge.service.RagAnswerService.Outcome;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

// 웹 계층만 확인 (주소·로그인·운영자 확인·입력 검사·응답 모양). 흐름은 InspectionServiceTest
@WebMvcTest(InspectionController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class InspectionControllerTest {

    private static final String URL = "/api/v1/production-jobs/100/inspection-questions";

    @Autowired MockMvc mockMvc;
    @MockitoBean AccountService accountService;
    @MockitoBean InspectionService inspectionService;

    private static MockHttpServletRequestBuilder ask(String role, String body) {
        return post(URL).with(csrf()).header("X-Dev-User-Id", "1").header("X-Dev-Role", role)
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void 로그인_안_하면_401() throws Exception {
        mockMvc.perform(post(URL).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"질문\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(inspectionService);
    }

    @Test
    void 고객이면_403() throws Exception {
        willThrow(new BusinessException(CommonErrorCode.FORBIDDEN)).given(accountService).requireActiveAdmin(any());

        mockMvc.perform(ask("CLIENT", "{\"question\":\"질문\"}")).andExpect(status().isForbidden());
        verifyNoInteractions(inspectionService);
    }

    @Test
    void 빈_질문이나_500자_초과는_400() throws Exception {
        mockMvc.perform(ask("ADMIN", "{\"question\":\"  \"}")).andExpect(status().isBadRequest());
        mockMvc.perform(ask("ADMIN", "{\"question\":\"" + "가".repeat(501) + "\"}")).andExpect(status().isBadRequest());
        verifyNoInteractions(inspectionService);
    }

    @Test
    void 답변과_출처를_돌려주고_ID는_문자열() throws Exception {
        given(inspectionService.ask(any(), eq(100L), eq("배송은?"))).willReturn(new InspectionAnswerView(
                Outcome.ANSWERED, "3일 걸립니다.", null, List.of(new Source("9", 3, "배송 > 기간", "본문"))));

        mockMvc.perform(ask("ADMIN", "{\"question\":\"배송은?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("ANSWERED"))
                .andExpect(jsonPath("$.data.answer").value("3일 걸립니다."))
                .andExpect(jsonPath("$.data.sources[0].chunkId").value("9"))
                .andExpect(jsonPath("$.data.sources[0].page").value(3))
                .andExpect(jsonPath("$.data.sources[0].title").value("배송 > 기간"));
    }

    @Test
    void 검수_단계가_아니면_409() throws Exception {
        given(inspectionService.ask(any(), eq(100L), any())).willThrow(new BusinessException(CommonErrorCode.INVALID_STATE));

        mockMvc.perform(ask("ADMIN", "{\"question\":\"질문\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }
}
