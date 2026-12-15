package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;

import static com.ragdesk.platform.application.entity.ProductionJobStatus.*;

final class JobTransitionPolicy {

    private JobTransitionPolicy() {
    }

    static void requireGenerationTransition(
        ProductionJobStatus current, ProductionJobStatus target) {
        boolean allowed = switch (target) {
            case GENERATING ->
                current == PAID || current == GENERATION_FAILED || current == TEST_FAILED;
            case TESTING, GENERATION_FAILED -> current == GENERATING;
            case INSPECTION, TEST_FAILED -> current == TESTING;
            // #46 최초 승인은 검수 중인 작업만 완료할 수 있다.
            case COMPLETED -> current == INSPECTION;
            default -> false;
        };

        if (!allowed) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
    }

    static void requireRetestTransition(ProductionJobStatus current) {
        if (current != TEST_FAILED && current != INSPECTION) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
    }

    static boolean canRequestSubmission(ProductionJobStatus current) {
        return current == CONSULTING;
    }

    static void requireSubmissionRequest(ProductionJobStatus current) {
        if (!canRequestSubmission(current)) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
    }

    static boolean canRequestRevision(ProductionJobStatus current) {
        return current == REVIEWING;
    }

    static void requireRevisionRequest(ProductionJobStatus current) {
        if (!canRequestRevision(current)) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
    }

    static boolean canSubmit(ProductionJobStatus current) {
        return current == SUBMISSION_REQUIRED || current == REVISION_REQUIRED;
    }

    static void requireSubmittable(ProductionJobStatus current) {
        if (!canSubmit(current)) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
    }

    static boolean canCancel(ProductionJobStatus current, Long paidPaymentId) {
        return paidPaymentId == null && switch (current) {
            case CONSULTING, SUBMISSION_REQUIRED, REVIEWING,
                 REVISION_REQUIRED, QUOTED, QUOTE_EXPIRED -> true;
            default -> false;
        };
    }

    static void requireCancelable(
        ProductionJobStatus current,
        Long paidPaymentId
    ) {
        if (!canCancel(current, paidPaymentId)) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
    }
}
