package com.ragdesk.platform.board.repository;

import com.ragdesk.platform.board.entity.BoardComment;
import com.ragdesk.platform.board.entity.BoardCommentStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface BoardCommentRepository extends JpaRepository<BoardComment, Long> {

    // API-10-06 댓글 목록. 보이는 댓글만, 오래된 순, cursorId보다 큰 id만 (null이면 첫 페이지)
    // 인덱스 ix_board_comments_post_id_status_id (post_id, status, id) 사용
    @Query("""
            select c from BoardComment c
            where c.postId = :postId and c.status = :status
              and (:cursorId is null or c.id > :cursorId)
            order by c.id asc
            """)
    List<BoardComment> findPage(@Param("postId") Long postId, @Param("status") BoardCommentStatus status,
                                @Param("cursorId") Long cursorId, Limit limit);

    // 목록·상세의 commentCount (보이는 댓글 수). 글이 여러 개여도 쿼리 1번
    @Query("""
            select new com.ragdesk.platform.board.repository.PostCommentCount(c.postId, count(c))
            from BoardComment c
            where c.postId in :postIds and c.status = :status
            group by c.postId
            """)
    List<PostCommentCount> countByPostIds(@Param("postIds") Collection<Long> postIds,
                                          @Param("status") BoardCommentStatus status);

    long countByPostIdAndStatus(Long postId, BoardCommentStatus status);

    // API-10-08: 이미 삭제되었거나 없는 댓글은 비어 있음 → 404
    Optional<BoardComment> findByIdAndStatus(Long id, BoardCommentStatus status);
}
