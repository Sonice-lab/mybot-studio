package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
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
public class ProductionJobTestQueryService {

    private final SubmissionQuestionEditService submissionQuestionEditService;
    private final EntityManager entityManager;

    /**
     * 테스트 실행을 등록하는 트랜잭션에서 작업을 잠그고 현재 제출본 정보를 읽는다.
     * 호출자는 같은 트랜잭션에서 실행 가능 상태를 확인하고 질문 스냅샷을 저장한다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public TestStartContext lockAndReadForTestStart(Long jobId) {
        submissionQuestionEditService.lockJob(jobId);

        // lockJob이 잠금과 함께 갱신한 작업 엔티티를 사용한다.
        ProductionJob job = entityManager.find(ProductionJob.class, jobId);
        Long submissionId = job.getCurrentSubmissionId();

        if (submissionId == null) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        Submission submission = entityManager.find(
            Submission.class, submissionId, LockModeType.PESSIMISTIC_WRITE
        );
        if (submission == null || !job.getId().equals(submission.getJobId())) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        try {
            // 잠금 전에 제출본을 읽었더라도 최신 질문 버전을 사용한다.
            entityManager.refresh(submission, LockModeType.PESSIMISTIC_WRITE);
        } catch (EntityNotFoundException exception) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        return new TestStartContext(
            job.getId(),
            job.getBotId(),
            job.getStatus(),
            submission.getId(),
            submission.getQuestionRevision(),
            submission.getPageCount(),
            job.getCandidateSettingId()
        );
    }

    public record TestStartContext(
        Long jobId,
        Long botId,
        ProductionJobStatus status,
        Long currentSubmissionId,
        int questionRevision,
        int pageCount,
        Long candidateSettingId
    ) {}
}
