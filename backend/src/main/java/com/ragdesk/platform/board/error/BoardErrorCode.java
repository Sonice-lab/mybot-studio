package com.ragdesk.platform.board.error;

import com.ragdesk.platform.global.error.ErrorCode;
import org.springframework.http.HttpStatus;

// 게시판 업무 오류 코드 (API 명세 부록 C.2). 공통 코드(400·401·403·404·429)는 CommonErrorCode를 쓴다
public enum BoardErrorCode implements ErrorCode {

    // 댓글을 허용하지 않는 글에 댓글을 쓰려 할 때 (BR-BRD-04)
    COMMENTS_DISABLED(HttpStatus.CONFLICT, "이 글에는 댓글을 쓸 수 없습니다.");

    private final HttpStatus status;
    private final String message;

    BoardErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    @Override
    public HttpStatus status() {
        return status;
    }

    @Override
    public String message() {
        return message;
    }
}
