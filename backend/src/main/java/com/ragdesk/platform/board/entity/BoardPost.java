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

// board_posts 테이블 (ERD 4.35, 테이블은 V3__board.sql)
// 작성자는 members를 연관 없이 ID로만 가진다 (모듈 규칙). 시각은 호출하는 쪽이 Clock으로 만들어 넘긴다
@Table(name = "board_posts")
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BoardPost {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private BoardPostCategory category;

    @Column(nullable = false, length = 100)
    private String title;

    // 일반 텍스트. 5,000자 이하는 서비스에서 검증한다
    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column(nullable = false)
    private boolean commentsEnabled;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BoardPostStatus status;

    @Column(nullable = false, updatable = false)
    private Long authorId;

    private Instant deletedAt;

    public static BoardPost publish(BoardPostCategory category, String title, String content,
                                    boolean commentsEnabled, Long authorId, Instant now) {
        BoardPost post = new BoardPost();
        post.category = category;
        post.title = title;
        post.content = content;
        post.commentsEnabled = commentsEnabled;
        post.status = BoardPostStatus.PUBLISHED;
        post.authorId = authorId;
        post.createdAt = now;
        post.updatedAt = now;
        return post;
    }

    // 분류는 바꾸지 않는다 (API-10-04)
    public void update(String title, String content, boolean commentsEnabled, Instant now) {
        this.title = title;
        this.content = content;
        this.commentsEnabled = commentsEnabled;
        this.updatedAt = now;
    }

    public void delete(Instant now) {
        this.status = BoardPostStatus.DELETED;
        this.deletedAt = now;
        this.updatedAt = now;
    }

    public boolean isPublished() {
        return status == BoardPostStatus.PUBLISHED;
    }
}
