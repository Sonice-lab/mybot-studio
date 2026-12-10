package com.ragdesk.platform.chatbot.widget;

import com.ragdesk.platform.chatbot.dto.WidgetBotView;
import com.ragdesk.platform.chatbot.service.ChatbotService;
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

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// 브라우저처럼 Accept: text/html로 요청
@WebMvcTest(WidgetFrameController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class WidgetFrameControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ChatbotService chatbotService;

    @Test
    void servesFrameWithPerBotCspAndNoCache() throws Exception {
        given(chatbotService.findWidgetBot("pub-7")).willReturn(
            new WidgetBotView(7L, true, List.of("https://shop.example:443", "http://localhost:3000"), null));

        mockMvc.perform(get("/widget/pub-7").accept(MediaType.TEXT_HTML))
            .andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
            .andExpect(header().string("Content-Security-Policy",
                endsWith("frame-ancestors https://shop.example http://localhost:3000")))
            .andExpect(header().string("Cache-Control", containsString("no-store")))
            .andExpect(header().doesNotExist("X-Frame-Options"))
            .andExpect(content().string(containsString("data-public-id=\"pub-7\"")))
            .andExpect(content().string(containsString(WidgetFramePage.ASSET_JS)));
    }

    @Test
    void unavailableBotStillGetsFrame() throws Exception {
        given(chatbotService.findWidgetBot("pub-off"))
            .willReturn(new WidgetBotView(8L, false, List.of("https://shop.example:443"), null));

        mockMvc.perform(get("/widget/pub-off").accept(MediaType.TEXT_HTML))
            .andExpect(status().isOk()); // 꺼짐 안내는 세션 API(409) 응답으로 위젯 화면이 처리
    }

    @Test
    void unknownPublicIdIsHtml404() throws Exception {
        given(chatbotService.findWidgetBot("pub-none"))
            .willThrow(new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        // 브라우저가 HTML만 받겠다고 해도 서버 오류(500)가 아니라 404 HTML
        mockMvc.perform(get("/widget/pub-none").accept(MediaType.TEXT_HTML))
            .andExpect(status().isNotFound())
            .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
            .andExpect(content().string(containsString("챗봇을 찾을 수 없습니다.")));
    }

    @Test
    void servesLoaderScriptWithShortCache() throws Exception {
        mockMvc.perform(get("/widget/loader.js"))
            .andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith("text/javascript"))
            .andExpect(header().string("Cache-Control", containsString("max-age=300")))
            .andExpect(content().string(containsString("ragdesk:init")));
    }

    @Test
    void loaderPathIsNotTreatedAsPublicId() throws Exception {
        mockMvc.perform(get("/widget/loader.js"));

        verifyNoInteractions(chatbotService); // {publicId} 매핑으로 가지 않음
    }
}
