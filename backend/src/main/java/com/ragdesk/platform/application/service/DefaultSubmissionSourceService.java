package com.ragdesk.platform.application.service;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DefaultSubmissionSourceService implements SubmissionSourceService {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public String findObjectKey(Long submissionId) {
        try {
            return jdbcTemplate.queryForObject(
                "SELECT object_key FROM submissions WHERE id = ?",
                String.class,
                submissionId
            );
        } catch (EmptyResultDataAccessException exception) {
            throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }
    }
}
