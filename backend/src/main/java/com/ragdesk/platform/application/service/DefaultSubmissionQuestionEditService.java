package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.Submission;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class DefaultSubmissionQuestionEditService implements SubmissionQuestionEditService {

    private final EntityManager entityManager;

    @Override
    public QuestionEditContext findForQuestionEdit(Long submissionId) {
        Submission submission = requireSubmission(submissionId);
        ProductionJob job = requireJob(submission.getJobId());

        boolean editable = switch (job.getStatus()) {
            case REVIEWING, PAID_REVISION_REVIEW, INSPECTION -> true;
            default -> false;
        };

        if (!submission.getId().equals(job.getCurrentSubmissionId()) || !editable) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        return new QuestionEditContext(job.getRoomId(), job.getId(), submission.getPageCount());
    }

    @Override
    public void lockJob(Long jobId) {
        ProductionJob job = requireJob(jobId);

        // 사전 확인에서 이미 읽은 작업을 잠그면서 DB 최신 상태로 갱신한다.
        refreshForUpdate(job);
    }

    @Override
    public void increaseQuestionRevision(Long submissionId) {
        Submission submission = requireSubmission(submissionId);

        // 작업 잠금을 기다리는 동안 다른 수정이 올린 버전을 반영한다.
        refreshForUpdate(submission);
        submission.increaseQuestionRevision();
    }

    private Submission requireSubmission(Long submissionId) {
        Submission submission = entityManager.find(Submission.class, submissionId);
        if (submission == null) {
            throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }
        return submission;
    }

    private ProductionJob requireJob(Long jobId) {
        ProductionJob job = entityManager.find(ProductionJob.class, jobId);
        if (job == null) {
            throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }
        return job;
    }

    private void refreshForUpdate(Object entity) {
        try {
            entityManager.refresh(entity, LockModeType.PESSIMISTIC_WRITE);
        } catch (EntityNotFoundException exception) {
            throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }
    }
}
