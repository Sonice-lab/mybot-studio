package com.ragdesk.platform.board.dto;

import com.ragdesk.platform.board.entity.BoardPost;
import com.ragdesk.platform.board.entity.BoardPostCategory;

import java.time.Instant;

// API-10-02 상세, 작성·수정 응답 (API 명세 부록 C.1 BoardPostDetail = BoardPostSummary 필드 + content 등)
// content는 일반 텍스트 그대로 돌려준다 (HTML을 해석하지 않음)
public record BoardPostDetail(String id, BoardPostCategory category, String title, long commentCount,
                              Instant createdAt, String content, boolean commentsEnabled, Instant updatedAt) {

    public static BoardPostDetail from(BoardPost post, long commentCount) {
        return new BoardPostDetail(String.valueOf(post.getId()), post.getCategory(), post.getTitle(), commentCount,
            post.getCreatedAt(), post.getContent(), post.isCommentsEnabled(), post.getUpdatedAt());
    }
}
