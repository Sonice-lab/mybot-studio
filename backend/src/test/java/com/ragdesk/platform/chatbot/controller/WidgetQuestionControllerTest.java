package com.ragdesk.platform.chatbot.controller;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.chatbot.ChatbotErrorCode;
import com.ragdesk.platform.chatbot.dto.QuestionRequest;
import com.ragdesk.platform.chatbot.dto.QuestionResponse;
import com.ragdesk.platform.chatbot.service.QuestionFacade;
import com.ragdesk.platform.global.config.SecurityConfig;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.knowledge.service.QuestionRewriter.Turn;
import com.ragdesk.platform.statistics.entity.QuestionOutcome.Outcome;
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

// 웹 계층만 확인 (로그인·CSRF 없이 열림, 헤더·IP 전달, context 전달, 응답 모양). 흐름은 QuestionFacadeTest
@WebMvcTest(WidgetQuestionController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class WidgetQuestionControllerTest {

    private static final String VISITOR_IP = "203.0.113.9";

    @Autowired MockMvc mockMvc;
    @MockitoBean QuestionFacade questionFacade;

    private static MockHttpServletRequestBuilder ask(String body) {
        return post("/api/v1/widget/pub-7/questions")
                .header("Authorization", "Bearer widget-token")
                .with(request -> {
                    request.setRemoteAddr(VISITOR_IP);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void 로그인_없이_질문하고_이전_대화_context를_받는다() throws Exception {
        given(questionFacade.ask("pub-7", "Bearer widget-token", VISITOR_IP, new QuestionRequest("key-1", "배송은?",
                        List.of(new Turn("안녕", "네")))))
                .willReturn(new QuestionResponse(Outcome.ANSWERED, "3일 걸립니다.", 1, null, null));

        mockMvc.perform(ask("""
                        {"requestKey":"key-1","question":"배송은?","context":[{"question":"안녕","answer":"네"}]}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("ANSWERED"))
                .andExpect(jsonPath("$.data.answer").value("3일 걸립니다."))
                .andExpect(jsonPath("$.data.chargedTokens").value(1))
                .andExpect(jsonPath("$.data.citations").doesNotExist());
    }

    @Test
    void 답하지_못하면_문의처를_준다() throws Exception {
        given(questionFacade.ask(eq("pub-7"), eq("Bearer widget-token"), eq(VISITOR_IP), eq(new QuestionRequest("key-1", "날씨?", null))))
                .willReturn(new QuestionResponse(Outcome.FALLBACK, null, 0, "010-0000-0000", null));

        mockMvc.perform(ask("{\"requestKey\":\"key-1\",\"question\":\"날씨?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("FALLBACK"))
                .andExpect(jsonPath("$.data.chargedTokens").value(0))
                .andExpect(jsonPath("$.data.contactText").value("010-0000-0000"));
    }

    @Test
    void 같은_요청을_다시_보내면_409() throws Exception {
        given(questionFacade.ask("pub-7", "Bearer widget-token", VISITOR_IP, new QuestionRequest("key-1", "배송은?", null)))
                .willThrow(new BusinessException(ChatbotErrorCode.QUESTION_ALREADY_PROCESSED));

        mockMvc.perform(ask("{\"requestKey\":\"key-1\",\"question\":\"배송은?\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("QUESTION_ALREADY_PROCESSED"));
    }
}
