package com.ragdesk.platform.board.controller;

import com.ragdesk.platform.board.dto.BoardPostDetail;
import com.ragdesk.platform.board.dto.BoardPostSummary;
import com.ragdesk.platform.board.entity.BoardPostCategory;
import com.ragdesk.platform.board.service.BoardPostService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.global.response.CursorPage;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 게시글 조회 (#226, API-10-01·02). 로그인한 클라이언트·운영자. 위젯 경로(/widget/**)에는 열지 않음
// 경로는 기본 JWT 체인(anyRequest().authenticated())에 속하므로 SecurityConfig는 고치지 않음
@RestController
@RequestMapping("/api/v1/board/posts")
public class BoardPostController {

    private final BoardPostService postService;

    public BoardPostController(BoardPostService postService) {
        this.postService = postService;
    }

    // API-10-01. category 없으면 공지, cursor 없으면 첫 페이지. 알 수 없는 category는 400
    @GetMapping
    public ApiResponse<CursorPage<BoardPostSummary>> list(
        @AuthenticationPrincipal LoginUser loginUser,
        @RequestParam(name = "category", required = false) BoardPostCategory category,
        @RequestParam(name = "cursor", required = false) String cursor) {
        return ApiResponse.of(postService.list(loginUser, category, cursor));
    }

    // API-10-02
    @GetMapping("/{postId}")
    public ApiResponse<BoardPostDetail> get(@AuthenticationPrincipal LoginUser loginUser,
                                            @PathVariable(name = "postId") Long postId) {
        return ApiResponse.of(postService.get(loginUser, postId));
    }
}
