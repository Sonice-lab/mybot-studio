package com.ragdesk.platform.board.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.board.dto.BoardPostDetail;
import com.ragdesk.platform.board.entity.BoardPostCategory;
import com.ragdesk.platform.board.service.BoardPostService;
import com.ragdesk.platform.global.config.SecurityConfig;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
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

// 웹 계층만 확인 (로그인·입력 검증·응답 상태·응답 모양). 권한·상태 규칙은 BoardPostServiceWriteTest
@WebMvcTest(AdminBoardPostController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class AdminBoardPostControllerTest {

    private static final Instant T = Instant.parse("2026-12-16T03:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BoardPostService postService;

    @Test
    void createReturns201WithDetail() throws Exception {
        given(postService.create(any(), any(), any(), any(), any())).willReturn(detail(true));

        mockMvc.perform(asAdmin(post("/api/v1/admin/board/posts"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"category\":\"NOTICE\",\"title\":\"점검 안내\",\"content\":\"내용\",\"commentsEnabled\":true}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.id").value("31"))
            .andExpect(jsonPath("$.data.commentsEnabled").value(true));

        verify(postService).create(any(), eq(BoardPostCategory.NOTICE), eq("점검 안내"), eq("내용"), eq(true));
    }

    @Test
    void createWithoutOptionalFieldsPassesNulls() throws Exception {
        given(postService.create(any(), any(), any(), any(), any())).willReturn(detail(true));

        mockMvc.perform(asAdmin(post("/api/v1/admin/board/posts"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"제목\",\"content\":\"내용\"}"))
            .andExpect(status().isCreated());

        verify(postService).create(any(), isNull(), eq("제목"), eq("내용"), isNull());
    }

    @Test
    void createRejectsBlankOrTooLongValues() throws Exception {
        String longTitle = "가".repeat(101);
        String longContent = "나".repeat(5001);

        // 빈 제목, 공백만 있는 본문, 길이 초과 제목·본문은 모두 400 + 어느 필드가 틀렸는지
        mockMvc.perform(asAdmin(post("/api/v1/admin/board/posts")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"\",\"content\":\"   \"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(asAdmin(post("/api/v1/admin/board/posts")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"" + longTitle + "\",\"content\":\"내용\"}"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(asAdmin(post("/api/v1/admin/board/posts")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"제목\",\"content\":\"" + longContent + "\"}"))
            .andExpect(status().isBadRequest());

        verifyNoInteractions(postService);
    }

    @Test
    void createWithUnknownCategoryIs400() throws Exception {
        mockMvc.perform(asAdmin(post("/api/v1/admin/board/posts")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"category\":\"NEWS\",\"title\":\"제목\",\"content\":\"내용\"}"))
            .andExpect(status().isBadRequest());

        verifyNoInteractions(postService);
    }

    @Test
    void clientIsForbiddenWhenServiceRejects() throws Exception {
        given(postService.create(any(), any(), any(), any(), any()))
            .willThrow(new BusinessException(CommonErrorCode.FORBIDDEN));

        mockMvc.perform(asClient(post("/api/v1/admin/board/posts")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"제목\",\"content\":\"내용\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void updateReturns200AndRequiresCommentsEnabled() throws Exception {
        given(postService.update(any(), anyLong(), any(), any(), anyBoolean())).willReturn(detail(false));

        mockMvc.perform(asAdmin(put("/api/v1/admin/board/posts/31")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"수정\",\"content\":\"내용\",\"commentsEnabled\":false}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.commentsEnabled").value(false));
        verify(postService).update(any(), eq(31L), eq("수정"), eq("내용"), eq(false));

        // commentsEnabled를 빠뜨리면 400 (설정이 실수로 덮어써지지 않게)
        mockMvc.perform(asAdmin(put("/api/v1/admin/board/posts/31")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"수정\",\"content\":\"내용\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void updateOfDeletedPostIs404() throws Exception {
        given(postService.update(any(), anyLong(), any(), any(), anyBoolean()))
            .willThrow(new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        mockMvc.perform(asAdmin(put("/api/v1/admin/board/posts/31")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"수정\",\"content\":\"내용\",\"commentsEnabled\":true}"))
            .andExpect(status().isNotFound());
    }

    @Test
    void deleteReturns204() throws Exception {
        mockMvc.perform(asAdmin(delete("/api/v1/admin/board/posts/31")))
            .andExpect(status().isNoContent());

        verify(postService).delete(any(), eq(31L));
    }

    @Test
    void deleteOfDeletedPostIs404() throws Exception {
        willThrow(new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND)).given(postService).delete(any(), eq(31L));

        mockMvc.perform(asAdmin(delete("/api/v1/admin/board/posts/31")))
            .andExpect(status().isNotFound());
    }

    @Test
    void requiresLogin() throws Exception {
        // CSRF 토큰은 붙여서 "토큰이 없어서"가 아니라 "로그인하지 않아서" 막히는지 확인
        mockMvc.perform(post("/api/v1/admin/board/posts").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"제목\",\"content\":\"내용\"}"))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/admin/board/posts/31").with(csrf())).andExpect(status().isUnauthorized());

        verifyNoInteractions(postService);
    }

    @Test
    void writeWithoutCsrfTokenIsRejected() throws Exception {
        mockMvc.perform(post("/api/v1/admin/board/posts").contentType(MediaType.APPLICATION_JSON)
                .header("X-Dev-User-Id", "2").header("X-Dev-Role", "ADMIN")
                .content("{\"title\":\"제목\",\"content\":\"내용\"}"))
            .andExpect(status().isForbidden());

        verifyNoInteractions(postService);
    }

    private static BoardPostDetail detail(boolean commentsEnabled) {
        return new BoardPostDetail("31", BoardPostCategory.NOTICE, "점검 안내", 0, T, "내용", commentsEnabled, T);
    }

    private static MockHttpServletRequestBuilder asAdmin(MockHttpServletRequestBuilder request) {
        return request.with(csrf()).header("X-Dev-User-Id", "2").header("X-Dev-Role", "ADMIN");
    }

    private static MockHttpServletRequestBuilder asClient(MockHttpServletRequestBuilder request) {
        return request.with(csrf()).header("X-Dev-User-Id", "1").header("X-Dev-Role", "CLIENT");
    }
}
