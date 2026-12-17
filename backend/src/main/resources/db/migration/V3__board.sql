-- =====================================================================
-- V3: 게시판 (#226) — 공지(P0), 이벤트(P2는 분류 값만 미리 허용)
-- 기준: docs/erd.md 4.35 / MySQL 8.4
-- V2 공통 규칙을 따른다: 상태·분류는 VARCHAR + Java Enum (DB CHECK 없음), FK는 기본 RESTRICT
-- 글·댓글은 삭제하지 않고 status를 DELETED로 바꾼다(소프트 삭제)
-- =====================================================================

-- 4.35 게시글
CREATE TABLE board_posts (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    created_at       DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at       DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    category         VARCHAR(20)  NOT NULL DEFAULT 'NOTICE',
    title            VARCHAR(100) NOT NULL,
    content          TEXT         NOT NULL,
    comments_enabled BOOLEAN      NOT NULL DEFAULT TRUE,
    status           VARCHAR(20)  NOT NULL DEFAULT 'PUBLISHED',
    author_id        BIGINT       NOT NULL,
    deleted_at       DATETIME(6)  NULL,
    PRIMARY KEY (id),
    KEY ix_board_posts_category_status_id (category, status, id),
    KEY ix_board_posts_author_id (author_id),
    CONSTRAINT fk_board_posts_author_id FOREIGN KEY (author_id) REFERENCES members (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 4.35 댓글
CREATE TABLE board_comments (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    created_at DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    post_id    BIGINT       NOT NULL,
    author_id  BIGINT       NOT NULL,
    content    VARCHAR(500) NOT NULL,
    status     VARCHAR(20)  NOT NULL DEFAULT 'VISIBLE',
    deleted_at DATETIME(6)  NULL,
    PRIMARY KEY (id),
    KEY ix_board_comments_post_id_status_id (post_id, status, id),
    KEY ix_board_comments_author_id (author_id),
    CONSTRAINT fk_board_comments_post_id FOREIGN KEY (post_id) REFERENCES board_posts (id),
    CONSTRAINT fk_board_comments_author_id FOREIGN KEY (author_id) REFERENCES members (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
