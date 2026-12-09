package com.ragdesk.platform.chatbot.widget;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

// AC-18: 위젯 토큰과 관리 인증은 서로 대신 쓸 수 없음
// 반대 방향(관리 JWT 키 → 위젯 거절)은 WidgetTokenServiceTest.managementJwtKeyCannotSignWidgetToken
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class WidgetAuthIsolationTest {

    @Autowired MockMvc mockMvc;
    @Autowired WidgetTokenService widgetTokenService;

    @Test
    void widgetTokenCannotAccessManagementApi() throws Exception {
        String widgetToken = widgetTokenService.issue(7L, "pub-7", "https://shop.example:443").token();

        mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + widgetToken))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }
}
