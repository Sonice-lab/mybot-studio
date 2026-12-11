package com.ragdesk.platform.application.error;

import com.ragdesk.platform.global.error.ErrorCode;
import org.springframework.http.HttpStatus;

public enum ApplicationErrorCode implements ErrorCode {

    INITIAL_JOB_EXISTS(HttpStatus.CONFLICT, "진행 중인 최초 제작 작업이 있습니다.");

    private final HttpStatus status;
    private final String message;

    ApplicationErrorCode(HttpStatus status, String message) {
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
