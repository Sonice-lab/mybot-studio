package com.ragdesk.platform.global.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.global.config.SecurityConfig;
import com.ragdesk.platform.global.health.HealthController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

// 운영(prod) 프로파일에서는 가짜 로그인 헤더를 보내도 로그인되지 않아야 함
@WebMvcTest(HealthController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("prod")
class DevLoginProdProfileTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void devLoginHeaderIsIgnoredInProd() throws Exception {
        mockMvc.perform(get("/api/anything").header("X-Dev-User-Id", "1").header("X-Dev-Role", "OPERATOR"))
                .andExpect(status().isUnauthorized());
    }

}
