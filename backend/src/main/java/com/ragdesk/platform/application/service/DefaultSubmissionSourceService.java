package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.repository.SubmissionRepository;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DefaultSubmissionSourceService implements SubmissionSourceService {

    private final SubmissionRepository submissionRepository;

    @Override
    public String findObjectKey(Long submissionId) {
        return submissionRepository.findObjectKeyById(submissionId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }
}
