package com.ragdesk.platform.payment.refund.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import com.ragdesk.platform.payment.refund.service.RefundEligibilityService.IneligibleReason;
import com.ragdesk.platform.payment.refund.service.RefundEligibilityService.PaymentFacts;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class RefundEligibilityServiceTest {

    private final RefundRequestRepository requestRepository = mock(RefundRequestRepository.class);
    private final RefundEligibilityService service = new RefundEligibilityService(requestRepository);

    @Test
    void allowsCompletedInitialProductionWithNoPriorRefundOrBlockingRequest() {
        var result = service.evaluate(
            new PaymentFacts("PRODUCTION", "PAID", 100, 0, "INITIAL", "COMPLETED"),
            false
        );

        assertThat(result.eligible()).isTrue();
        assertThat(result.reason()).isNull();
        verifyNoInteractions(requestRepository);
    }

    @ParameterizedTest
    @MethodSource("ineligiblePayments")
    void returnsTheReasonWhyAnApplicationIsBlocked(
        PaymentFacts facts, boolean hasBlockingRequest, IneligibleReason expectedReason
    ) {
        var result = service.evaluate(facts, hasBlockingRequest);

        assertThat(result.eligible()).isFalse();
        assertThat(result.reason()).isEqualTo(expectedReason);
        verifyNoInteractions(requestRepository);
    }

    @Test
    void returnsBlockingBotIdsForThePage() {
        List<Long> botIds = List.of(10L, 20L);
        when(requestRepository.findBlockingBotIds(botIds, RefundEligibilityService.CLOSED_STATUSES))
            .thenReturn(List.of(20L));

        assertThat(service.findBlockingBotIds(botIds)).containsExactly(20L);
    }

    @Test
    void skipsTheRepositoryWhenThePageHasNoBots() {
        assertThat(service.findBlockingBotIds(List.of())).isEmpty();
        verifyNoInteractions(requestRepository);
    }

    private static Stream<Arguments> ineligiblePayments() {
        return Stream.of(
            Arguments.of(
                new PaymentFacts("TOKEN", "PAID", 100, 0, null, null),
                false, IneligibleReason.UNSUPPORTED_PAYMENT_KIND
            ),
            Arguments.of(
                new PaymentFacts("PRODUCTION", "REFUNDED", 100, 100, "INITIAL", "COMPLETED"),
                false, IneligibleReason.NO_REFUNDABLE_BALANCE
            ),
            Arguments.of(
                new PaymentFacts("PRODUCTION", "FAILED", 100, 0, "INITIAL", "COMPLETED"),
                false, IneligibleReason.PAYMENT_NOT_PAID
            ),
            Arguments.of(
                new PaymentFacts("PRODUCTION", "PAID", 100, 0, "REPLACEMENT", "COMPLETED"),
                false, IneligibleReason.NOT_INITIAL_PRODUCTION
            ),
            Arguments.of(
                new PaymentFacts("PRODUCTION", "PAID", 100, 0, "INITIAL", "IN_PROGRESS"),
                false, IneligibleReason.PRODUCTION_NOT_COMPLETED
            ),
            Arguments.of(
                new PaymentFacts("PRODUCTION", "PAID", 100, 20, "INITIAL", "COMPLETED"),
                false, IneligibleReason.PAYMENT_ALREADY_REFUNDED
            ),
            Arguments.of(
                new PaymentFacts("PRODUCTION", "PAID", 100, 0, "INITIAL", "COMPLETED"),
                true, IneligibleReason.REFUND_REQUEST_BLOCKS_APPLICATION
            ),
            // 제작 불가 판정(#80)으로 자동 등록된 환불: 제작 완료 전이라도 "환불 진행 중"이 먼저
            Arguments.of(
                new PaymentFacts("PRODUCTION", "PAID", 100, 0, "INITIAL", "IN_PROGRESS"),
                true, IneligibleReason.REFUND_REQUEST_BLOCKS_APPLICATION
            )
        );
    }
}
