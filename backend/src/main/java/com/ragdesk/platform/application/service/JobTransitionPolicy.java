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

    /**
     * #80 제작 불가 판정은 결제 후 아직 완료되지 않은 작업에만 할 수 있다.
     * 이미 IMPOSSIBLE이면 불가 (같은 판정을 다시 내리지 못함). 환불 시작 가능 상태에서 IMPOSSIBLE만 뺀 범위다.
     */
    static boolean canJudgeImpossible(ProductionJobStatus current) {
        return switch (current) {
            case PAID, GENERATING, TESTING, GENERATION_FAILED, TEST_FAILED,
                 INSPECTION, PAID_REVISION_REVIEW -> true;
            default -> false;
        };
    }

    static void requireImpossibleJudgement(ProductionJobStatus current) {
        if (!canJudgeImpossible(current)) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
    }

    // #80 판정 철회는 IMPOSSIBLE인 작업에만 가능 (PG가 시작되어 REFUNDING이 되면 불가)
    static boolean canWithdrawImpossible(ProductionJobStatus current) {
        return current == IMPOSSIBLE;
    }

    static void requireImpossibleWithdrawal(ProductionJobStatus current) {
        if (!canWithdrawImpossible(current)) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
    }

    /**
     * #31에서 환불 대상으로 선정한 결제 완료·미완료 제작 작업의 시작 상태를 검증한다.
     * 결제 연결과 환불 대상 선정 여부는 호출 서비스에서 별도로 검증한다.
     */
    static void requireRefundStart(ProductionJobStatus current) {
        boolean allowed = switch (current) {
            case PAID, GENERATING, TESTING, GENERATION_FAILED, TEST_FAILED,
                 INSPECTION, PAID_REVISION_REVIEW, IMPOSSIBLE -> true;
            default -> false;
        };

        if (!allowed) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
    }

    /**
     * #31 환불 성공 반영은 실행 시작이 기록된 제작 작업에만 적용한다.
     */
    static void requireRefundCompletion(ProductionJobStatus current) {
        if (current != REFUNDING) {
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
