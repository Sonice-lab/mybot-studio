package com.ragdesk.platform.board.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.board.dto.BoardPostDetail;
import com.ragdesk.platform.board.dto.BoardPostSummary;
import com.ragdesk.platform.board.entity.BoardPostCategory;
import com.ragdesk.platform.board.service.BoardPostService;
import com.ragdesk.platform.global.config.SecurityConfig;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.PageResult;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

// 웹 계층만 확인 (로그인·응답 모양·파라미터 변환). 조회 규칙은 BoardPostServiceTest
@WebMvcTest(BoardPostController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class BoardPostControllerTest {

    private static final Instant T = Instant.parse("2026-12-16T03:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BoardPostService postService;

    @Test
    void listReturnsPageAndDefaultsToNoCategoryFirstPageAndNoKeyword() throws Exception {
        BoardPostSummary item = new BoardPostSummary("31", BoardPostCategory.NOTICE, "점검 안내", 2, T);
        given(postService.list(any(), any(), anyInt(), any()))
            .willReturn(new PageResult<>(List.of(item), 1, 10, 25, 3));

        mockMvc.perform(asClient(get("/api/v1/board/posts")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].id").value("31"))
            .andExpect(jsonPath("$.data.items[0].category").value("NOTICE"))
            .andExpect(jsonPath("$.data.items[0].title").value("점검 안내"))
            .andExpect(jsonPath("$.data.items[0].commentCount").value(2))
            .andExpect(jsonPath("$.data.page").value(1))
            .andExpect(jsonPath("$.data.size").value(10))
            .andExpect(jsonPath("$.data.totalElements").value(25))
            .andExpect(jsonPath("$.data.totalPages").value(3));

        verify(postService).list(any(), isNull(), eq(1), isNull());
    }

    @Test
    void listPassesCategoryPageAndKeyword() throws Exception {
        given(postService.list(any(), any(), anyInt(), any()))
            .willReturn(new PageResult<>(List.of(), 2, 10, 0, 0));

        mockMvc.perform(asAdmin(get("/api/v1/board/posts")
                .param("category", "EVENT").param("page", "2").param("keyword", "점검")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items").isEmpty())
            .andExpect(jsonPath("$.data.page").value(2))
            .andExpect(jsonPath("$.data.totalPages").value(0));

        verify(postService).list(any(), eq(BoardPostCategory.EVENT), eq(2), eq("점검"));
    }

    @Test
    void nonNumericPageIs400() throws Exception {
        mockMvc.perform(asClient(get("/api/v1/board/posts").param("page", "abc")))
            .andExpect(status().isBadRequest());

        verifyNoInteractions(postService);
    }

    @Test
    void unknownCategoryIs400() throws Exception {
        mockMvc.perform(asClient(get("/api/v1/board/posts").param("category", "NEWS")))
            .andExpect(status().isBadRequest());

        verifyNoInteractions(postService);
    }

    @Test
    void detailReturnsContentAndCommentsEnabled() throws Exception {
        BoardPostDetail detail = new BoardPostDetail("31", BoardPostCategory.NOTICE, "점검 안내", 0, T,
            "<script>alert(1)</script>", true, T);
        given(postService.get(any(), anyLong())).willReturn(detail);

        mockMvc.perform(asClient(get("/api/v1/board/posts/31")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.id").value("31"))
            // HTML은 해석하지 않고 글자 그대로 돌려준다 (AC-75)
            .andExpect(jsonPath("$.data.content").value("<script>alert(1)</script>"))
            .andExpect(jsonPath("$.data.commentsEnabled").value(true));
    }

    @Test
    void deletedOrMissingPostIs404() throws Exception {
        given(postService.get(any(), anyLong())).willThrow(new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        mockMvc.perform(asClient(get("/api/v1/board/posts/31")))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void requiresLogin() throws Exception {
        mockMvc.perform(get("/api/v1/board/posts")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/board/posts/31")).andExpect(status().isUnauthorized());

        verifyNoInteractions(postService);
    }

    @Test
    void nonNumericPostIdIs400() throws Exception {
        mockMvc.perform(asClient(get("/api/v1/board/posts/abc"))).andExpect(status().isBadRequest());

        verify(postService, never()).get(any(), anyLong());
    }

    private static MockHttpServletRequestBuilder asClient(MockHttpServletRequestBuilder request) {
        return request.header("X-Dev-User-Id", "1").header("X-Dev-Role", "CLIENT");
    }

    private static MockHttpServletRequestBuilder asAdmin(MockHttpServletRequestBuilder request) {
        return request.header("X-Dev-User-Id", "2").header("X-Dev-Role", "ADMIN");
    }
}
