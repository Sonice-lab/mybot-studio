package com.ragdesk.platform.board.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

// board_comments 테이블 (ERD 4.35, 테이블은 V3__board.sql). 수정 기능 없음, 삭제는 상태만 바꾼다
@Table(name = "board_comments")
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BoardComment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Column(nullable = false, updatable = false)
    private Long postId;

    @Column(nullable = false, updatable = false)
    private Long authorId;

    // 일반 텍스트, 500자 이하는 서비스에서 검증한다
    @Column(nullable = false, updatable = false, length = 500)
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BoardCommentStatus status;

    private Instant deletedAt;

    public static BoardComment write(Long postId, Long authorId, String content, Instant now) {
        BoardComment comment = new BoardComment();
        comment.postId = postId;
        comment.authorId = authorId;
        comment.content = content;
        comment.status = BoardCommentStatus.VISIBLE;
        comment.createdAt = now;
        comment.updatedAt = now;
        return comment;
    }

    public void delete(Instant now) {
        this.status = BoardCommentStatus.DELETED;
        this.deletedAt = now;
        this.updatedAt = now;
    }

    public boolean isVisible() {
        return status == BoardCommentStatus.VISIBLE;
    }
}
