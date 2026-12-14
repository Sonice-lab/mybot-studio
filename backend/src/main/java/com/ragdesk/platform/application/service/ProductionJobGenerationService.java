package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.support.service.WorkEventSignalService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class ProductionJobGenerationService {

    private final EntityManager entityManager;
    private final WorkEventSignalService workEventSignalService;

    public ProductionJobGenerationService(
        EntityManager entityManager,
        WorkEventSignalService workEventSignalService
    ) {
        this.entityManager = entityManager;
        this.workEventSignalService = workEventSignalService;
    }

    public void markGenerating(Long jobId) {
        transition(jobId, ProductionJobStatus.GENERATING);
    }

    public void markTesting(Long jobId) {
        transition(jobId, ProductionJobStatus.TESTING);
    }

    public void markGenerationFailed(Long jobId) {
        transition(jobId, ProductionJobStatus.GENERATION_FAILED);
    }

    public void markInspection(Long jobId) {
        transition(jobId, ProductionJobStatus.INSPECTION);
    }

    public void markTestFailed(Long jobId) {
        transition(jobId, ProductionJobStatus.TEST_FAILED);
    }

    public void markRetesting(Long jobId) {
        transition(jobId, ProductionJobStatus.TESTING, JobTransitionPolicy::requireRetestTransition);
    }

    private void transition(Long jobId, ProductionJobStatus target) {
        transition(jobId, target,
            current -> JobTransitionPolicy.requireGenerationTransition(current, target));
    }

    private void transition(
        Long jobId,
        ProductionJobStatus target,
        Consumer<ProductionJobStatus> requireTransition
    ) {
        ProductionJob job = entityManager.find(ProductionJob.class, jobId);
        if (job == null) {
            throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }

        try {
            entityManager.refresh(job, LockModeType.PESSIMISTIC_WRITE);
        } catch (EntityNotFoundException exception) {
            throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }

        requireTransition.accept(job.getStatus());
        job.changeStatus(target);
        workEventSignalService.appendWorkEventSignal(job.getRoomId(), job.getId());
    }
}
