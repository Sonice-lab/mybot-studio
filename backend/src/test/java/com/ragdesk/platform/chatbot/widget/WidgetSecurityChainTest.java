package com.ragdesk.platform.chatbot.widget;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.ragdesk.platform.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

// 위젯 경로는 관리 체인(JWT·CSRF)과 분리된 체인을 탐 (#30)
// 보안 체인 통과 여부만 확인: 401·403이면 체인에서 막힌 것 (컨트롤러 동작은 각 컨트롤러 테스트)
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class WidgetSecurityChainTest {

    @Autowired MockMvc mockMvc;

    @Test
    void 위젯_API_POST는_JWT와_CSRF_없이_보안_체인을_통과한다() throws Exception {
        mockMvc.perform(post("/api/v1/widget/any-public-id/sessions")
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            // 컨트롤러 입력 검증(400)까지 도달 = JWT·CSRF 없이 보안 체인 통과
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 위젯_토큰_형식의_Bearer는_관리_JWT로_해석되지_않는다() throws Exception {
        mockMvc.perform(post("/api/v1/widget/any-public-id/no-such-endpoint")
                .header("Authorization", "Bearer not-a-management-jwt")
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            // 존재하지 않는 경로라 404 = Bearer가 있어도 관리 JWT로 해석되지 않고 체인을 통과
            .andExpect(status().isNotFound());
    }

    @Test
    void 위젯_경로_응답에는_X_Frame_Options가_없다() throws Exception {
        mockMvc.perform(get("/widget/any-public-id"))
            .andExpect(header().doesNotExist("X-Frame-Options"));
    }

    @Test
    void 관리_API는_그대로_JWT가_필요하다() throws Exception {
        mockMvc.perform(get("/api/v1/me"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void 관리_API는_그대로_X_Frame_Options_DENY다() throws Exception {
        mockMvc.perform(get("/api/v1/me"))
            .andExpect(header().string("X-Frame-Options", "DENY"));
    }

    @Test
    void 위젯_정적_파일_경로는_로그인_없이_보안_체인을_통과한다() throws Exception {
        // 401이면 관리 체인에 걸린 것. test 프로파일엔 로컬 서빙이 없어 404가 정상
        mockMvc.perform(get("/widget-assets/widget-frame.js"))
            .andExpect(status().isNotFound());
    }
}
