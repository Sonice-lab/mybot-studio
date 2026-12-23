package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.payment.refund.entity.RefundKind;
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

    // #69 일반 토큰 환불 자격 표시용: 최초 환불 등으로 챗봇 전체가 막힌 챗봇 (bots.refund_block과 같은 기준)
    @Transactional(readOnly = true)
    public Set<Long> findRefundBlockedBotIds(Collection<Long> botIds) {
        if (botIds.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(requestRepository.findRefundBlockedBotIds(botIds, CLOSED_STATUSES, RefundKind.GENERAL_TOKEN));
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
        // 진행 중인 환불을 먼저 봄: 제작 불가 판정(#80)으로 자동 등록된 환불은 제작 완료 전이라도 "환불 진행 중"으로 안내
        if (hasBlockingRequest) {
            return new Eligibility(IneligibleReason.REFUND_REQUEST_BLOCKS_APPLICATION);
        }
        if (!"COMPLETED".equals(payment.jobStatus())) {
            return new Eligibility(IneligibleReason.PRODUCTION_NOT_COMPLETED);
        }
        if (payment.refundedAmount() != 0) {
            return new Eligibility(IneligibleReason.PAYMENT_ALREADY_REFUNDED);
        }
        return new Eligibility(null);
    }

    /**
     * 일반 토큰 환불 자격 (#69, BR-REF-01·04): 한 개도 쓰지 않고 예약도 없는 충전 건만 전액.
     * 여러 조건에 해당하면 검사 순서상 첫 사유를 반환한다.
     */
    public Eligibility evaluateToken(TokenFacts payment) {
        if (payment.amount() <= payment.refundedAmount()) {
            return new Eligibility(IneligibleReason.NO_REFUNDABLE_BALANCE);
        }
        if (!"PAID".equals(payment.paymentStatus())) {
            return new Eligibility(IneligibleReason.PAYMENT_NOT_PAID);
        }
        if (payment.refundedAmount() != 0) {
            return new Eligibility(IneligibleReason.PAYMENT_ALREADY_REFUNDED);
        }
        if (payment.botRefundBlocked() || payment.lotRefundLocked()) {
            return new Eligibility(IneligibleReason.REFUND_REQUEST_BLOCKS_APPLICATION);
        }
        if (payment.used() != 0 || payment.reserved() != 0 || payment.available() != payment.initialQty()) {
            return new Eligibility(IneligibleReason.TOKENS_USED);
        }
        return new Eligibility(null);
    }

    // botRefundBlocked: 최초 환불 진행 중 (findRefundBlockedBotIds). 나머지는 결제와 그 결제의 유료 묶음 값
    public record TokenFacts(
        String paymentStatus,
        long amount,
        long refundedAmount,
        boolean botRefundBlocked,
        int initialQty,
        int available,
        int reserved,
        int used,
        boolean lotRefundLocked
    ) {}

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
        REFUND_REQUEST_BLOCKS_APPLICATION,
        TOKENS_USED // #69 일반 토큰: 일부 사용 또는 예약 중

    }

    // #70 탈퇴 조건 확인: 챗봇들의 끝나지 않은 환불 (요청 ID, 챗봇 ID). 잠그지 않음
    @Transactional(readOnly = true)
    public List<OpenRefund> findUnfinishedRefunds(Collection<Long> botIds) {
        if (botIds.isEmpty()) {
            return List.of();
        }
        return requestRepository.findUnfinishedByBotIds(botIds).stream()
            .map(request -> new OpenRefund(request.getId(), request.getBotId()))
            .toList();
    }

    // #70 탈퇴 조건 확인: 최초 환불이 완료되어 종료된 챗봇. 남은 충전 토큰은 최초 환불 정산 대상 (BR-REF-02)
    @Transactional(readOnly = true)
    public Set<Long> findInitialRefundedBotIds(Collection<Long> botIds) {
        if (botIds.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(requestRepository.findBotIdsWithCompleted(botIds, RefundKind.INITIAL, RefundStatus.COMPLETED));
    }

    public record OpenRefund(long refundId, long botId) {}
}
