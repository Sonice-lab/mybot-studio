package com.ragdesk.platform.knowledge.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.config.SecurityConfig;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.dto.TestQuestionView;
import com.ragdesk.platform.knowledge.entity.TestQuestionKind;
import com.ragdesk.platform.knowledge.service.TestQuestionService;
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

// 웹 계층만 확인 (주소·로그인·운영자 확인·요청 검증·응답 모양). 업무 규칙은 TestQuestionServiceTest
// 로그인은 개발용 헤더(X-Dev-User-Id, X-Dev-Role)로
@WebMvcTest(TestQuestionController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class TestQuestionControllerTest {

    private static final String URL = "/api/v1/submissions/100/test-questions";
    private static final String BODY = """
            {"questions":[{"id":"7","text":"배송은 며칠 걸리나요?","kind":"CUSTOMER","expectedPages":[2],"enabled":true}]}
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AccountService accountService;

    @MockitoBean
    private TestQuestionService testQuestionService;

    private static MockHttpServletRequestBuilder as(String role, MockHttpServletRequestBuilder request) {
        return request.header("X-Dev-User-Id", "1").header("X-Dev-Role", role)
                .with(csrf()).contentType(MediaType.APPLICATION_JSON);
    }

    @Test
    void 로그인_안_하면_401() throws Exception {
        mockMvc.perform(put(URL).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(testQuestionService);
    }

    @Test
    void 고객이면_403이고_서비스를_부르지_않는다() throws Exception {
        willThrow(new BusinessException(CommonErrorCode.FORBIDDEN)).given(accountService).requireActiveAdmin(any());

        mockMvc.perform(as("CLIENT", put(URL)).content(BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(testQuestionService);
    }

    @Test
    void questions가_없으면_400() throws Exception {
        mockMvc.perform(as("ADMIN", put(URL)).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        verifyNoInteractions(testQuestionService);
    }

    @Test
    void 운영자가_수정하면_data_items로_감싸고_ID는_문자열() throws Exception {
        given(testQuestionService.editByAdmin(any(), eq(100L), anyList())).willReturn(List.of(
                new TestQuestionView("7", "배송은 며칠 걸리나요?", TestQuestionKind.CUSTOMER, List.of(2), true)));

        mockMvc.perform(as("ADMIN", put(URL)).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").value("7"))
                .andExpect(jsonPath("$.data.items[0].kind").value("CUSTOMER"))
                .andExpect(jsonPath("$.data.items[0].expectedPages[0]").value(2));
        // 작성자 id는 body가 아니라 로그인 정보에서
        verify(testQuestionService).editByAdmin(eq(new LoginUser(1L, Role.ADMIN)), eq(100L), anyList());
    }
}
