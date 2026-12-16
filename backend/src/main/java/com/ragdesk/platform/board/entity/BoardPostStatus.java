package com.ragdesk.platform.board.entity;

// 게시글 상태. 삭제는 행을 지우지 않고 DELETED로 바꾼다 (복구 기능 없음)
public enum BoardPostStatus {
    PUBLISHED,
    DELETED
}
