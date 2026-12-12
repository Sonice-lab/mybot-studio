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
            case GENERATING -> current == PAID || current == GENERATION_FAILED;
            case TESTING, GENERATION_FAILED -> current == GENERATING;
            default -> false;
        };

        if (!allowed) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
    }

    static void requireSubmissionRequest(ProductionJobStatus current) {
        if (current != CONSULTING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
    }

    static void requireRevisionRequest(ProductionJobStatus current) {
        if (current != REVIEWING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
    }

    static void requireSubmittable(ProductionJobStatus current) {
        if (current != SUBMISSION_REQUIRED && current != REVISION_REQUIRED) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
    }

    static void requireCancelable(
        ProductionJobStatus current,
        Long paidPaymentId
    ) {
        boolean beforePayment = switch (current) {
            case CONSULTING, SUBMISSION_REQUIRED, REVIEWING,
                 REVISION_REQUIRED, QUOTED, QUOTE_EXPIRED -> true;
            default -> false;
        };

        if (!beforePayment || paidPaymentId != null) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
    }
}
