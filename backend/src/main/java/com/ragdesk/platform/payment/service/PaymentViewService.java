package com.ragdesk.platform.payment.service;

import com.ragdesk.platform.application.service.ProductionJobRefundQueryService;
import com.ragdesk.platform.application.service.ProductionJobRefundQueryService.JobFacts;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.payment.dto.PaymentView;
import com.ragdesk.platform.payment.refund.service.RefundEligibilityService;
import com.ragdesk.platform.payment.refund.service.RefundEligibilityService.PaymentFacts;
import com.ragdesk.platform.payment.repository.PaymentQueryRow;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class PaymentViewService {

    private final PaymentQueryService paymentQueryService;
    private final ProductionJobRefundQueryService jobQueryService;
    private final RefundEligibilityService refundEligibilityService;

    public PaymentViewService(
        PaymentQueryService paymentQueryService,
        ProductionJobRefundQueryService jobQueryService,
        RefundEligibilityService refundEligibilityService
    ) {
        this.paymentQueryService = paymentQueryService;
        this.jobQueryService = jobQueryService;
        this.refundEligibilityService = refundEligibilityService;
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

        var paymentIds = productionPayments.stream()
            .map(PaymentQueryRow::id)
            .toList();
        var botIds = productionPayments.stream()
            .map(PaymentQueryRow::botId)
            .collect(Collectors.toSet());

        // 4단계에서 페이지를 자른 결과만 조회하므로 항목마다 제작·환불 쿼리가 추가되지 않는다.
        Map<Long, JobFacts> jobs = jobQueryService.findByPaymentIds(paymentIds);
        Set<Long> blockingBotIds = refundEligibilityService.findBlockingBotIds(botIds);

        return payments.stream()
            .map(payment -> toView(
                payment, jobs.get(payment.id()), blockingBotIds.contains(payment.botId())
            ))
            .toList();
    }

    private PaymentView toView(
        PaymentQueryRow payment, JobFacts job, boolean hasBlockingRequest
    ) {
        var facts = new PaymentFacts(
            payment.kind(),
            payment.status(),
            payment.amount(),
            payment.refundedAmount(),
            job == null ? null : job.kind(),
            job == null ? null : job.status()
        );
        var eligibility = refundEligibilityService.evaluate(facts, hasBlockingRequest);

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
            eligibility.reason() == null ? null : eligibility.reason().name()
        );
    }
}
