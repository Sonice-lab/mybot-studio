package com.ragdesk.platform.board.dto;

import com.ragdesk.platform.board.entity.BoardPost;
import com.ragdesk.platform.board.entity.BoardPostCategory;

import java.time.Instant;

// API-10-01 목록 항목 (API 명세 부록 C.1 BoardPostSummary). BIGINT ID는 문자열 (conventions 6장)
// commentCount는 보이는 댓글 수 (삭제된 댓글 제외)
public record BoardPostSummary(String id, BoardPostCategory category, String title, long commentCount,
                               Instant createdAt) {

    public static BoardPostSummary from(BoardPost post, long commentCount) {
        return new BoardPostSummary(String.valueOf(post.getId()), post.getCategory(), post.getTitle(),
            commentCount, post.getCreatedAt());
    }
}
