package com.ragdesk.platform.application.service;

public interface SubmissionSourceService {
    String findObjectKey(Long submissionId); // 없으면 BusinessException(RESOURCE_NOT_FOUND)
}
