package com.ragdesk.platform.application.error;

import com.ragdesk.platform.global.error.BusinessException;

public class InitialJobExistsException extends BusinessException {

    private final String jobId;
    private final String roomId;

    public InitialJobExistsException(Long jobId, Long roomId) {
        super(ApplicationErrorCode.INITIAL_JOB_EXISTS);
        this.jobId = jobId.toString();
        this.roomId = roomId.toString();
    }

    public String jobId() {
        return jobId;
    }

    public String roomId() {
        return roomId;
    }
}
