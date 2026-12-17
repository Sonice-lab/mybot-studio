package com.ragdesk.platform.board.controller;

import com.ragdesk.platform.board.dto.BoardPostCreateRequest;
import com.ragdesk.platform.board.dto.BoardPostDetail;
import com.ragdesk.platform.board.dto.BoardPostUpdateRequest;
import com.ragdesk.platform.board.service.BoardPostService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

// 운영자 공지 작성·수정·삭제 (#226, API-10-03~05). 운영자 확인은 서비스가 requireActiveAdmin으로 함
// 작성자는 요청 본문이 아니라 로그인 정보로만 정한다 (본문에 authorId 같은 값이 있어도 쓰지 않음)
@RestController
@RequestMapping("/api/v1/admin/board/posts")
public class AdminBoardPostController {

    private final BoardPostService postService;

    public AdminBoardPostController(BoardPostService postService) {
        this.postService = postService;
    }

    // API-10-03
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<BoardPostDetail> create(@AuthenticationPrincipal LoginUser loginUser,
                                               @Valid @RequestBody BoardPostCreateRequest request) {
        return ApiResponse.of(postService.create(loginUser, request.category(), request.title(),
            request.content(), request.commentsEnabled()));
    }

    // API-10-04
    @PutMapping("/{postId}")
    public ApiResponse<BoardPostDetail> update(@AuthenticationPrincipal LoginUser loginUser,
                                               @PathVariable(name = "postId") Long postId,
                                               @Valid @RequestBody BoardPostUpdateRequest request) {
        return ApiResponse.of(postService.update(loginUser, postId, request.title(), request.content(),
            request.commentsEnabled()));
    }

    // API-10-05
    @DeleteMapping("/{postId}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal LoginUser loginUser,
                                       @PathVariable(name = "postId") Long postId) {
        postService.delete(loginUser, postId);
        return ResponseEntity.noContent().build();
    }
}
