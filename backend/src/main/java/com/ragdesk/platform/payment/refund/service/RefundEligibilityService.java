package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * #31 고객 환불 신청과 #39 결제 조회가 공유하는 1차 환불 자격 정책.
 *
 * 조회 결과는 조회 시점의 자격을 나타낸다. 실제 신청은 RefundApplyService에서
 * 소유권을 확인하고 챗봇과 결제 행을 잠근 뒤 현재 상태를 다시 검증한다.
 */
@Service
public class RefundEligibilityService {

    // #31 신청 차단을 해제하는 상태만 제외한다. FAILED 등 차단을 유지하는 상태는
    // #39 자격 조회와 #31 중복 신청 검사에서 모두 신청을 막는다.
    static final List<RefundStatus> CLOSED_STATUSES =
        Arrays.stream(RefundStatus.values()).filter(RefundStatus::releasesBlock).toList();

    private final RefundRequestRepository requestRepository;

    public RefundEligibilityService(RefundRequestRepository requestRepository) {
        this.requestRepository = requestRepository;
    }

    @Transactional(readOnly = true)
    public Set<Long> findBlockingBotIds(Collection<Long> botIds) {
        if (botIds.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(requestRepository.findBlockingBotIds(botIds, CLOSED_STATUSES));
    }

    /**
     * 전달받은 결제·제작 상태와 기존 신청의 차단 여부로 자격을 판단한다.
     * 여러 조건에 해당하면 검사 순서상 첫 사유를 반환하며, 신청 가능하면 사유는 null이다.
     *
     * @param hasBlockingRequest 같은 챗봇에 신규 환불 신청을 차단하는 요청이 있는지 여부
     */
    public Eligibility evaluate(PaymentFacts payment, boolean hasBlockingRequest) {
        if (!"PRODUCTION".equals(payment.orderKind())) {
            return new Eligibility(IneligibleReason.UNSUPPORTED_PAYMENT_KIND);
        }
        if (payment.amount() <= payment.refundedAmount()) {
            return new Eligibility(IneligibleReason.NO_REFUNDABLE_BALANCE);
        }
        if (!"PAID".equals(payment.paymentStatus())) {
            return new Eligibility(IneligibleReason.PAYMENT_NOT_PAID);
        }
        if (!"INITIAL".equals(payment.jobKind())) {
            return new Eligibility(IneligibleReason.NOT_INITIAL_PRODUCTION);
        }
        if (!"COMPLETED".equals(payment.jobStatus())) {
            return new Eligibility(IneligibleReason.PRODUCTION_NOT_COMPLETED);
        }
        if (payment.refundedAmount() != 0) {
            return new Eligibility(IneligibleReason.PAYMENT_ALREADY_REFUNDED);
        }
        if (hasBlockingRequest) {
            return new Eligibility(IneligibleReason.REFUND_REQUEST_BLOCKS_APPLICATION);
        }
        return new Eligibility(null);
    }

    public record PaymentFacts(
        String orderKind,
        String paymentStatus,
        long amount,
        long refundedAmount,
        String jobKind,
        String jobStatus
    ) {}

    public record Eligibility(IneligibleReason reason) {

        public boolean eligible() {
            return reason == null;
        }
    }

    // #39 PaymentView.refundIneligibleReason에 사용하는 코드. 값 변경 시 API 소비처를 함께 확인한다.
    public enum IneligibleReason {
        UNSUPPORTED_PAYMENT_KIND,
        NO_REFUNDABLE_BALANCE,
        PAYMENT_NOT_PAID,
        NOT_INITIAL_PRODUCTION,
        PRODUCTION_NOT_COMPLETED,
        PAYMENT_ALREADY_REFUNDED,
        REFUND_REQUEST_BLOCKS_APPLICATION
    }
}
