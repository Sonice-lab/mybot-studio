package com.ragdesk.platform.support.error;

import com.ragdesk.platform.global.error.ErrorCode;
import org.springframework.http.HttpStatus;

public enum SupportErrorCode implements ErrorCode {
    ROOM_ASSIGNED_TO_OTHER;

    @Override
    public HttpStatus status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String message() {
        return "다른 운영자가 담당 중입니다.";
    }
}
