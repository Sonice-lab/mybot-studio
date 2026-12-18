package com.ragdesk.platform.board.controller;

import com.ragdesk.platform.board.dto.BoardCommentRequest;
import com.ragdesk.platform.board.dto.BoardCommentView;
import com.ragdesk.platform.board.service.BoardCommentService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.global.response.CursorPage;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

// 댓글 목록·작성·삭제 (#226, API-10-06~08). 로그인한 클라이언트·운영자. 위젯 경로에는 열지 않음
@RestController
@RequestMapping("/api/v1/board")
public class BoardCommentController {

    private final BoardCommentService commentService;

    public BoardCommentController(BoardCommentService commentService) {
        this.commentService = commentService;
    }

    // API-10-06
    @GetMapping("/posts/{postId}/comments")
    public ApiResponse<CursorPage<BoardCommentView>> list(
        @AuthenticationPrincipal LoginUser loginUser,
        @PathVariable(name = "postId") Long postId,
        @RequestParam(name = "cursor", required = false) String cursor) {
        return ApiResponse.of(commentService.list(loginUser, postId, cursor));
    }

    // API-10-07
    @PostMapping("/posts/{postId}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<BoardCommentView> create(@AuthenticationPrincipal LoginUser loginUser,
                                                @PathVariable(name = "postId") Long postId,
                                                @Valid @RequestBody BoardCommentRequest request) {
        return ApiResponse.of(commentService.create(loginUser, postId, request.content()));
    }

    // API-10-08
    @DeleteMapping("/comments/{commentId}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal LoginUser loginUser,
                                       @PathVariable(name = "commentId") Long commentId) {
        commentService.delete(loginUser, commentId);
        return ResponseEntity.noContent().build();
    }
}
