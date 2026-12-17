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
import com.ragdesk.platform.application.dto.JobView;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.knowledge.KnowledgeErrorCode;
import com.ragdesk.platform.knowledge.dto.ApprovalView;
import com.ragdesk.platform.knowledge.service.ApprovalService;
import com.ragdesk.platform.knowledge.service.InspectionService;
import com.ragdesk.platform.knowledge.service.RagAnswerService.Outcome;
import java.time.Instant;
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
    @MockitoBean ApprovalService approvalService;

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

    private static MockHttpServletRequestBuilder approve(String body) {
        return post("/api/v1/production-jobs/100/approve").with(csrf()).header("X-Dev-User-Id", "1").header("X-Dev-Role", "ADMIN")
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void 검수_확인_체크가_없거나_false면_400이고_승인하지_않는다() throws Exception {
        mockMvc.perform(approve("{}")).andExpect(status().isBadRequest());
        mockMvc.perform(approve("{\"manualInspectionConfirmed\":false}")).andExpect(status().isBadRequest());
        verifyNoInteractions(approvalService);
    }

    @Test
    void 승인하면_작업과_챗봇_활성_버전을_돌려준다() throws Exception {
        Instant now = Instant.parse("2026-12-15T00:00:00Z");
        JobView job = new JobView("100", "INITIAL", "7", "8", ProductionJobStatus.COMPLETED, "제작 완료", "1", now, now);
        given(approvalService.approve(any(), eq(100L))).willReturn(new ApprovalView(job, "7", "3"));

        mockMvc.perform(approve("{\"manualInspectionConfirmed\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.job.id").value("100"))
                .andExpect(jsonPath("$.data.botId").value("7"))
                .andExpect(jsonPath("$.data.activeVersionId").value("3"));
    }

    @Test
    void 테스트_미통과면_409_TEST_NOT_PASSED() throws Exception {
        given(approvalService.approve(any(), eq(100L))).willThrow(new BusinessException(KnowledgeErrorCode.TEST_NOT_PASSED));

        mockMvc.perform(approve("{\"manualInspectionConfirmed\":true}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEST_NOT_PASSED"));
    }
}
