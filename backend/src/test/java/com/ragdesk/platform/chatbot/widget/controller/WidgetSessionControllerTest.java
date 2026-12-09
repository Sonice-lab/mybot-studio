package com.ragdesk.platform.chatbot.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.chatbot.dto.PublicSettings;
import com.ragdesk.platform.chatbot.dto.WidgetSessionView;
import com.ragdesk.platform.chatbot.widget.WidgetErrorCode;
import com.ragdesk.platform.chatbot.widget.WidgetSessionService;
import com.ragdesk.platform.global.config.SecurityConfig;
import com.ragdesk.platform.global.error.BusinessException;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

// 웹 계층만 확인 (로그인·CSRF 없이 통과, 상태 코드, 응답 모양, IP 전달). 검사 순서는 WidgetSessionServiceTest
@WebMvcTest(WidgetSessionController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class WidgetSessionControllerTest {

    private static final String URL = "/api/v1/widget/pub-7/sessions";
    private static final String VISITOR_IP = "203.0.113.9";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private WidgetSessionService widgetSessionService;

    @Test
    void createsSessionWithoutLoginOrCsrf() throws Exception {
        PublicSettings settings = new PublicSettings("상담봇", "예시상점", "안녕하세요", "#3366FF", null, null);
        given(widgetSessionService.issue("pub-7", "https://shop.example", VISITOR_IP))
            .willReturn(new WidgetSessionView("widget-token", Instant.parse("2026-12-09T03:10:00Z"), settings));

        mockMvc.perform(session("{\"parentOrigin\":\"https://shop.example\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.token").value("widget-token"))
            .andExpect(jsonPath("$.data.expiresAt").value("2026-12-09T03:10:00Z"))
            .andExpect(jsonPath("$.data.publicSettings.botName").value("상담봇"));

        verify(widgetSessionService).issue("pub-7", "https://shop.example", VISITOR_IP);
    }

    @Test
    void blankParentOriginIsValidationFailed() throws Exception {
        mockMvc.perform(session("{\"parentOrigin\":\" \"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verifyNoInteractions(widgetSessionService);
    }

    @Test
    void notAllowedOriginIs403() throws Exception {
        given(widgetSessionService.issue(any(), any(), any()))
            .willThrow(new BusinessException(WidgetErrorCode.ORIGIN_NOT_ALLOWED));

        mockMvc.perform(session("{\"parentOrigin\":\"https://evil.example\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("ORIGIN_NOT_ALLOWED"));
    }

    private static MockHttpServletRequestBuilder session(String body) {
        return post(URL)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body)
            .with(request -> {
                request.setRemoteAddr(VISITOR_IP);
                return request;
            });
    }
}
