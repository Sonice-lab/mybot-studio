package com.ragdesk.platform.board.entity;

// 게시글 분류. P0는 NOTICE만 작성할 수 있다. EVENT는 P2에서 사용 (DB 컬럼은 VARCHAR라 값 추가에 DDL 불필요)
public enum BoardPostCategory {
    NOTICE,
    EVENT
}
