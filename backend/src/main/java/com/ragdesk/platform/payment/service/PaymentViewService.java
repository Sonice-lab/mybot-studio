package com.ragdesk.platform.payment.service;

import com.ragdesk.platform.application.service.ProductionJobRefundQueryService;
import com.ragdesk.platform.application.service.ProductionJobRefundQueryService.JobFacts;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.payment.dto.PaymentView;
import com.ragdesk.platform.payment.refund.service.RefundEligibilityService;
import com.ragdesk.platform.payment.refund.service.RefundEligibilityService.Eligibility;
import com.ragdesk.platform.payment.refund.service.RefundEligibilityService.IneligibleReason;
import com.ragdesk.platform.payment.refund.service.RefundEligibilityService.PaymentFacts;
import com.ragdesk.platform.payment.refund.service.RefundEligibilityService.TokenFacts;
import com.ragdesk.platform.payment.refund.service.RefundLinkQueryService;
import com.ragdesk.platform.payment.repository.PaymentQueryRow;
import com.ragdesk.platform.token.service.TokenLotRefundService.PaidLot;
import com.ragdesk.platform.token.service.TokenWalletQueryService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class PaymentViewService {

    private final PaymentQueryService paymentQueryService;
    private final ProductionJobRefundQueryService jobQueryService;
    private final RefundEligibilityService refundEligibilityService;
    private final TokenWalletQueryService tokenWalletQueryService;
    private final RefundLinkQueryService refundLinkQueryService;

    public PaymentViewService(
        PaymentQueryService paymentQueryService,
        ProductionJobRefundQueryService jobQueryService,
        RefundEligibilityService refundEligibilityService,
        TokenWalletQueryService tokenWalletQueryService,
        RefundLinkQueryService refundLinkQueryService
    ) {
        this.paymentQueryService = paymentQueryService;
        this.jobQueryService = jobQueryService;
        this.refundEligibilityService = refundEligibilityService;
        this.tokenWalletQueryService = tokenWalletQueryService;
        this.refundLinkQueryService = refundLinkQueryService;
    }

    public CursorPage<PaymentView> listPayments(
        LoginUser actor, String cursor, Integer requestedLimit
    ) {
        var page = paymentQueryService.listPayments(actor, cursor, requestedLimit);
        return new CursorPage<>(toViews(page.items()), page.nextCursor());
    }

    public PaymentView getPayment(LoginUser actor, Long paymentId) {
        var payment = paymentQueryService.getPayment(actor, paymentId);
        return toViews(List.of(payment)).getFirst();
    }

    private List<PaymentView> toViews(List<PaymentQueryRow> payments) {
        var productionPayments = payments.stream()
            .filter(payment -> "PRODUCTION".equals(payment.kind()))
            .toList();
        var tokenPayments = payments.stream()
            .filter(payment -> "TOKEN".equals(payment.kind()))
            .toList();

        var paymentIds = productionPayments.stream()
            .map(PaymentQueryRow::id)
            .toList();
        var botIds = productionPayments.stream()
            .map(PaymentQueryRow::botId)
            .collect(Collectors.toSet());

        // 4단계에서 페이지를 자른 결과만 조회하므로 항목마다 제작·환불 쿼리가 추가되지 않는다.
        Map<Long, JobFacts> jobs = jobQueryService.findByPaymentIds(paymentIds);
        Set<Long> blockingBotIds = refundEligibilityService.findBlockingBotIds(botIds);

        // #69 일반 토큰 환불: 충전 결제의 유료 묶음(잠그지 않음)과 최초 환불로 막힌 챗봇
        Map<Long, PaidLot> lots = tokenWalletQueryService.findPaidLotsByPaymentIds(
            tokenPayments.stream().map(PaymentQueryRow::id).toList());
        Set<Long> refundBlockedBotIds = refundEligibilityService.findRefundBlockedBotIds(
            tokenPayments.stream().map(PaymentQueryRow::botId).collect(Collectors.toSet()));

        // 환불 상세 링크 (#69): 이 페이지 결제들의 환불 요청 ID
        Map<Long, Long> refundIds = refundLinkQueryService.findRefundIdsByPaymentIds(
            payments.stream().map(PaymentQueryRow::id).toList());

        Map<Long, Long> blockingRefundIds = refundLinkQueryService.findBlockingRefundIdsByBotIds(refundBlockedBotIds);

        return payments.stream()
            .map(payment -> {
                if (!"TOKEN".equals(payment.kind())) {
                    return toView(payment,
                        productionEligibility(payment, jobs.get(payment.id()), blockingBotIds.contains(payment.botId())),
                        refundIds.get(payment.id()));
                }
                PaidLot lot = lots.get(payment.id());
                var eligibility = tokenEligibility(payment, lot, refundBlockedBotIds.contains(payment.botId()));
                Long refundId = blockedByBotRefund(eligibility, lot)
                    ? blockingRefundIds.get(payment.botId())
                    : refundIds.get(payment.id());
                return toView(payment, eligibility, refundId);
            })
            .toList();
    }

    // 제작비 환불 때문에 막힌 충전 결제인지. 이때는 예전에 반려된 신청이 아니라 지금 막고 있는 환불로 연결 (#69)
    // 충전 건 자체가 잠겨 있으면(일반 토큰 환불 진행 중 등) 그 결제의 환불이 맞으므로 제외
    private boolean blockedByBotRefund(Eligibility eligibility, PaidLot lot) {
        return eligibility.reason() == IneligibleReason.REFUND_REQUEST_BLOCKS_APPLICATION && !lot.refundLocked();
    }

    private Eligibility productionEligibility(PaymentQueryRow payment, JobFacts job, boolean hasBlockingRequest) {
        var facts = new PaymentFacts(
            payment.kind(),
            payment.status(),
            payment.amount(),
            payment.refundedAmount(),
            job == null ? null : job.kind(),
            job == null ? null : job.status()
        );
        return refundEligibilityService.evaluate(facts, hasBlockingRequest);
    }

    // 묶음이 없으면(지급 전·지연 결제) 일반 토큰 환불 대상 아님
    private Eligibility tokenEligibility(PaymentQueryRow payment, PaidLot lot, boolean botRefundBlocked) {
        if (lot == null) {
            return new Eligibility(IneligibleReason.UNSUPPORTED_PAYMENT_KIND);
        }
        return refundEligibilityService.evaluateToken(new TokenFacts(
            payment.status(), payment.amount(), payment.refundedAmount(), botRefundBlocked,
            lot.initialQty(), lot.available(), lot.reserved(), lot.used(), lot.refundLocked()));
    }

    private PaymentView toView(PaymentQueryRow payment, Eligibility eligibility, Long refundRequestId) {
        return new PaymentView(
            payment.id().toString(),
            payment.orderId().toString(),
            payment.botId().toString(),
            payment.kind(),
            payment.productName(),
            payment.amount(),
            payment.currency(),
            payment.paidAt(),
            payment.status(),
            payment.refundedAmount(),
            eligibility.eligible(),
            eligibility.reason() == null ? null : eligibility.reason().name(),
            refundRequestId == null ? null : refundRequestId.toString()
        );
    }
}
