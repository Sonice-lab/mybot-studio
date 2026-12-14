package com.ragdesk.platform.token.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.global.config.SecurityConfig;
import com.ragdesk.platform.token.service.TokenProductCatalog;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(TokenProductController.class)
@Import({SecurityConfig.class, TokenProductCatalog.class})
@ActiveProfiles("test")
class TokenProductControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void listsProductsInSpecShape() throws Exception {
        mockMvc.perform(get("/api/v1/token-products")
                .header("X-Dev-User-Id", "1").header("X-Dev-Role", "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.products[0].code").value("TOKEN_500"))
            .andExpect(jsonPath("$.data.products[0].quantity").value(500))
            .andExpect(jsonPath("$.data.products[0].amount").value(10000))
            .andExpect(jsonPath("$.data.products[0].currency").value("KRW"))
            .andExpect(jsonPath("$.data.products[0].productName").doesNotExist());;
    }

    @Test
    void requiresLogin() throws Exception {
        mockMvc.perform(get("/api/v1/token-products"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

    }
}
