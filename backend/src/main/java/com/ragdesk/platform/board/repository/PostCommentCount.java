package com.ragdesk.platform.board.repository;

// 글별 보이는 댓글 수 (목록에서 한 번의 그룹 쿼리로 가져온다)
public record PostCommentCount(Long postId, long count) {
}
