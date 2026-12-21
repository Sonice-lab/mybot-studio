package com.ragdesk.platform.chatbot.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.chatbot.ChatbotErrorCode;
import com.ragdesk.platform.chatbot.dto.BotView;
import com.ragdesk.platform.chatbot.entity.BotLifecycle;
import com.ragdesk.platform.chatbot.service.BotManagementService;
import com.ragdesk.platform.global.config.SecurityConfig;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

// 웹 계층만 확인 (주소·로그인·요청 검증·응답 모양·상태 코드). 업무 규칙은 BotManagementServiceTest
// AccountService는 #26 구현 전이라 가짜로, 로그인은 개발용 헤더(X-Dev-User-Id)로
@WebMvcTest(BotController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class BotControllerTest {

    private static final long WORKSPACE_ID = 10L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AccountService accountService;

    @MockitoBean
    private BotManagementService botManagementService;

    @BeforeEach
    void setUp() {
        given(accountService.requireWorkspace(any())).willReturn(WORKSPACE_ID);
    }

    private static MockHttpServletRequestBuilder asClient(MockHttpServletRequestBuilder request) {
        return request.header("X-Dev-User-Id", "1").header("X-Dev-Role", "CLIENT");
    }

    private static BotView sampleView() {
        return new BotView("5", "쇼핑몰 도우미", "샵", BotLifecycle.ISSUED, true, false, true, null,
                "안녕하세요", "#3366FF", "고객센터", "https://shop.com/contact");
    }

    @Test
    void 로그인_안_하면_401() throws Exception {
        mockMvc.perform(get("/api/v1/bots"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(botManagementService);
    }

    @Test
    void 목록은_data로_감싸고_ID는_문자열() throws Exception {
        given(botManagementService.list(WORKSPACE_ID)).willReturn(List.of(sampleView()));

        mockMvc.perform(asClient(get("/api/v1/bots")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").value("5"))
                .andExpect(jsonPath("$.data.items[0].lifecycle").value("ISSUED"))
                .andExpect(jsonPath("$.data.items[0].manualActive").value(true))
                .andExpect(jsonPath("$.data.nextCursor").isEmpty());
    }

    @Test
    void 상세는_로그인한_사람의_워크스페이스로_찾는다() throws Exception {
        given(botManagementService.findById(5L, WORKSPACE_ID)).willReturn(sampleView());

        mockMvc.perform(asClient(get("/api/v1/bots/5")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.botName").value("쇼핑몰 도우미"));
        verify(botManagementService).findById(5L, WORKSPACE_ID);
    }

    @Test
    void 없는_챗봇이면_공통_오류_형식으로_404() throws Exception {
        given(botManagementService.findById(99L, WORKSPACE_ID))
                .willThrow(new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        mockMvc.perform(asClient(get("/api/v1/bots/99")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void 도메인_추가는_JSON_body를_받는다() throws Exception {
        mockMvc.perform(asClient(post("/api/v1/bots/5/origins")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"origin\":\"https://shop.com\"}"))
                .andExpect(status().isCreated());
        verify(botManagementService).addOrigin(eq(5L), eq(WORKSPACE_ID),
                org.mockito.ArgumentMatchers.argThat(r -> "https://shop.com".equals(r.origin())));
    }

    @Test
    void 도메인이_비어_있으면_400() throws Exception {
        mockMvc.perform(asClient(post("/api/v1/bots/5/origins")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"origin\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        verifyNoInteractions(botManagementService);
    }

    @Test
    void 도메인_삭제는_204() throws Exception {
        mockMvc.perform(asClient(delete("/api/v1/bots/5/origins/7")).with(csrf()))
                .andExpect(status().isNoContent());
        verify(botManagementService).deleteOrigin(5L, WORKSPACE_ID, 7L);
    }

    @Test
    void 켜기_끄기에_active가_없으면_400() throws Exception {
        mockMvc.perform(asClient(put("/api/v1/bots/5/activation")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(botManagementService);
    }

    @Test
    void 환불_차단_중_켜기는_409_REFUND_BLOCKED() throws Exception {
        given(botManagementService.changeActivation(eq(5L), eq(WORKSPACE_ID), any()))
                .willThrow(new BusinessException(ChatbotErrorCode.REFUND_BLOCKED));

        mockMvc.perform(asClient(put("/api/v1/bots/5/activation")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":true}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REFUND_BLOCKED"));
    }

    // --- API-06-08 표시 설정 수정 (#83) ---

    @Test
    void 표시_설정_수정은_보낸_항목만_서비스에_넘기고_BotView를_돌려준다() throws Exception {
        given(botManagementService.updateSettings(eq(5L), eq(WORKSPACE_ID), any())).willReturn(sampleView());

        mockMvc.perform(asClient(patch("/api/v1/bots/5/settings")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"botName\":\"새 이름\",\"color\":\"#112233\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("5"))
                .andExpect(jsonPath("$.data.welcome").value("안녕하세요"))
                .andExpect(jsonPath("$.data.color").value("#3366FF"));
        verify(botManagementService).updateSettings(eq(5L), eq(WORKSPACE_ID),
                org.mockito.ArgumentMatchers.argThat(r -> "새 이름".equals(r.botName())
                        && "#112233".equals(r.color()) && r.siteName() == null && r.welcome() == null));
    }

    @Test
    void 표시_설정_길이가_컬럼_상한을_넘으면_400() throws Exception {
        String tooLongName = "가".repeat(101);

        mockMvc.perform(asClient(patch("/api/v1/bots/5/settings")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"botName\":\"" + tooLongName + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        verifyNoInteractions(botManagementService);
    }

    @Test
    void 표시_설정_수정도_로그인이_필요하다() throws Exception {
        mockMvc.perform(patch("/api/v1/bots/5/settings").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"botName\":\"이름\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(botManagementService);
    }
}
