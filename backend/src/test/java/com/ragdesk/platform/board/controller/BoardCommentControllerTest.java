package com.ragdesk.platform.board.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.board.dto.BoardCommentView;
import com.ragdesk.platform.board.error.BoardErrorCode;
import com.ragdesk.platform.board.service.BoardCommentService;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.config.SecurityConfig;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import java.time.Instant;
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

// 웹 계층만 확인 (로그인·CSRF·입력 검증·응답 상태·오류 코드). 댓글 규칙은 BoardCommentServiceTest
@WebMvcTest(BoardCommentController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class BoardCommentControllerTest {

    private static final Instant T = Instant.parse("2026-12-16T03:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BoardCommentService commentService;

    @Test
    void listReturnsPageAndPassesCursor() throws Exception {
        BoardCommentView item = new BoardCommentView("5", "31", "고객 A", Role.CLIENT, true, "댓글", T);
        given(commentService.list(any(), anyLong(), any())).willReturn(new CursorPage<>(List.of(item), "next"));

        mockMvc.perform(asClient(get("/api/v1/board/posts/31/comments").param("cursor", "abc")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].id").value("5"))
            .andExpect(jsonPath("$.data.items[0].postId").value("31"))
            .andExpect(jsonPath("$.data.items[0].authorName").value("고객 A"))
            .andExpect(jsonPath("$.data.items[0].authorRole").value("CLIENT"))
            .andExpect(jsonPath("$.data.items[0].mine").value(true))
            .andExpect(jsonPath("$.data.nextCursor").value("next"));

        verify(commentService).list(any(), eq(31L), eq("abc"));
    }

    @Test
    void listWithoutCursorAsksFirstPage() throws Exception {
        given(commentService.list(any(), anyLong(), any())).willReturn(new CursorPage<>(List.of(), null));

        mockMvc.perform(asClient(get("/api/v1/board/posts/31/comments"))).andExpect(status().isOk());

        verify(commentService).list(any(), eq(31L), isNull());
    }

    @Test
    void createReturns201() throws Exception {
        given(commentService.create(any(), anyLong(), any()))
            .willReturn(new BoardCommentView("5", "31", null, Role.CLIENT, true, "<b>x</b>", T));

        mockMvc.perform(asClient(post("/api/v1/board/posts/31/comments")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"<b>x</b>\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.content").value("<b>x</b>"))
            .andExpect(jsonPath("$.data.authorName").doesNotExist());

        verify(commentService).create(any(), eq(31L), eq("<b>x</b>"));
    }

    @Test
    void createRejectsBlankOrTooLongContent() throws Exception {
        mockMvc.perform(asClient(post("/api/v1/board/posts/31/comments")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"   \"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(asClient(post("/api/v1/board/posts/31/comments")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"" + "가".repeat(501) + "\"}"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(asClient(post("/api/v1/board/posts/31/comments")).contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isBadRequest());

        verifyNoInteractions(commentService);
    }

    @Test
    void createOnCommentsDisabledPostIs409() throws Exception {
        given(commentService.create(any(), anyLong(), any()))
            .willThrow(new BusinessException(BoardErrorCode.COMMENTS_DISABLED));

        mockMvc.perform(asClient(post("/api/v1/board/posts/31/comments")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"댓글\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("COMMENTS_DISABLED"));
    }

    @Test
    void createTooOftenIs429() throws Exception {
        given(commentService.create(any(), anyLong(), any()))
            .willThrow(new BusinessException(CommonErrorCode.RATE_LIMITED));

        mockMvc.perform(asClient(post("/api/v1/board/posts/31/comments")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"댓글\"}"))
            .andExpect(status().isTooManyRequests())
            .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    @Test
    void deleteReturns204() throws Exception {
        mockMvc.perform(asClient(delete("/api/v1/board/comments/5"))).andExpect(status().isNoContent());

        verify(commentService).delete(any(), eq(5L));
    }

    @Test
    void deleteOthersCommentIs403AndMissingIs404() throws Exception {
        willThrow(new BusinessException(CommonErrorCode.FORBIDDEN)).given(commentService).delete(any(), eq(5L));
        willThrow(new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND)).given(commentService)
            .delete(any(), eq(6L));

        mockMvc.perform(asClient(delete("/api/v1/board/comments/5")))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(asClient(delete("/api/v1/board/comments/6")))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void requiresLogin() throws Exception {
        mockMvc.perform(get("/api/v1/board/posts/31/comments")).andExpect(status().isUnauthorized());
        // CSRF 토큰은 붙여서 "토큰이 없어서"가 아니라 "로그인하지 않아서" 막히는지 확인
        mockMvc.perform(post("/api/v1/board/posts/31/comments").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"댓글\"}"))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/v1/board/comments/5").with(csrf())).andExpect(status().isUnauthorized());

        verifyNoInteractions(commentService);
    }

    @Test
    void writeWithoutCsrfTokenIsRejected() throws Exception {
        mockMvc.perform(post("/api/v1/board/posts/31/comments").contentType(MediaType.APPLICATION_JSON)
                .header("X-Dev-User-Id", "1").header("X-Dev-Role", "CLIENT")
                .content("{\"content\":\"댓글\"}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/board/comments/5")
                .header("X-Dev-User-Id", "1").header("X-Dev-Role", "CLIENT"))
            .andExpect(status().isForbidden());

        verifyNoInteractions(commentService);
    }

    @Test
    void nonNumericIdsAre400() throws Exception {
        mockMvc.perform(asClient(get("/api/v1/board/posts/abc/comments"))).andExpect(status().isBadRequest());
        mockMvc.perform(asClient(delete("/api/v1/board/comments/abc"))).andExpect(status().isBadRequest());

        verifyNoInteractions(commentService);
    }

    // 쓰기 요청에는 CSRF 토큰을 붙인다 (관리 체인은 csrf.spa()로 POST·PUT·DELETE를 검사)
    private static MockHttpServletRequestBuilder asClient(MockHttpServletRequestBuilder request) {
        return request.with(csrf()).header("X-Dev-User-Id", "1").header("X-Dev-Role", "CLIENT");
    }
}
