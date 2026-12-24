package com.ragdesk.platform.payment.refund.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.ragdesk.platform.payment.refund.dto.RefundItemView;
import com.ragdesk.platform.payment.refund.dto.RefundView;
import com.ragdesk.platform.payment.refund.entity.RefundItem;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.repository.RefundItemRepository;
import com.ragdesk.platform.payment.refund.service.RefundViewAssembler.Viewer;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.payment.refund.service.InitialSettlementEstimator.Estimate;
import java.util.Map;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

// DB 없이 assembler만 확인: 목록 변환에서 항목 조회가 한 번만 일어나는지 (N+1 방지)
class RefundViewAssemblerTest {

    private static final Instant NOW = Instant.parse("2026-12-10T03:00:00Z");

    private final RefundItemRepository itemRepository = mock(RefundItemRepository.class);
    private final InitialSettlementEstimator estimator = mock(InitialSettlementEstimator.class);
    private final RefundViewAssembler assembler = new RefundViewAssembler(itemRepository, estimator);

    @Test
    void 목록은_항목을_한_번에_읽어_요청별로_나눠_붙인다() {
        given(itemRepository.findByRefundIdInOrderByIdAsc(List.of(1L, 2L))).willReturn(List.of(
            RefundItem.create(1L, 10L, 3000L, "exec-1", NOW),
            RefundItem.create(2L, 20L, 5000L, "exec-2", NOW),
            RefundItem.create(1L, 11L, 7000L, "exec-3", NOW)));

        List<RefundView> views = assembler.toViews(List.of(request(1L), request(2L)), Viewer.ADMIN);

        assertThat(views).extracting(RefundView::estimatedAmount).containsExactly(10000L, 5000L);
        assertThat(views.get(0).items()).extracting(RefundItemView::paymentId).containsExactly("10", "11");
        verify(itemRepository, times(1)).findByRefundIdInOrderByIdAsc(any());
        verify(itemRepository, never()).findByRefundIdOrderByIdAsc(anyLong());
    }

    @Test
    void 빈_목록이면_DB를_부르지_않는다() {
        assertThat(assembler.toViews(List.of(), Viewer.ADMIN)).isEmpty();
        verifyNoInteractions(itemRepository);
    }

    @Test
    void PG_실행_전_승인된_최초_환불은_충전_몫을_더하고_보류를_표시한다() {
        RefundRequest approved = request(1L);
        ReflectionTestUtils.setField(approved, "status", RefundStatus.APPROVED);
        given(itemRepository.findByRefundIdOrderByIdAsc(1L))
            .willReturn(List.of(RefundItem.create(1L, 10L, 50_000L, "exec-1", NOW)));
        given(estimator.estimate(List.of(7L))).willReturn(Map.of(7L, new Estimate(7_000L, true)));

        RefundView view = assembler.toView(approved, Viewer.ADMIN);

        assertThat(view.estimatedAmount()).isEqualTo(57_000L);
        assertThat(view.settlementHold()).isTrue();
    }

    @Test
    void PG_실행이_시작된_요청은_항목_합계만_쓴다() {
        RefundRequest started = request(1L);
        ReflectionTestUtils.setField(started, "status", RefundStatus.PROCESSING);
        ReflectionTestUtils.setField(started, "pgStartedAt", NOW);
        given(itemRepository.findByRefundIdOrderByIdAsc(1L))
            .willReturn(List.of(RefundItem.create(1L, 10L, 50_000L, "exec-1", NOW)));

        RefundView view = assembler.toView(started, Viewer.ADMIN);

        assertThat(view.estimatedAmount()).isEqualTo(50_000L); // 충전 몫은 이미 항목에 있음 → 두 번 세지 않음
        assertThat(view.settlementHold()).isFalse();
        verify(estimator).estimate(List.of()); // 계산할 챗봇이 없음
    }

    @Test
    void 제작_불가_사유는_운영자에게만_보이고_고객에게는_안내_문구로_보인다() {
        RefundRequest impossible = RefundRequest.requestBySystem(7L, 5L, RefundKind.INITIAL,
            "운영자만 보는 사유", "auto-1", NOW);
        ReflectionTestUtils.setField(impossible, "id", 1L);

        assertThat(assembler.toView(impossible, Viewer.ADMIN).reason()).isEqualTo("운영자만 보는 사유");
        assertThat(assembler.toView(impossible, Viewer.CUSTOMER).reason())
            .isEqualTo(RefundViewAssembler.IMPOSSIBLE_REASON_FOR_CUSTOMER);
    }

    @Test
    void 고객이_직접_쓴_신청_사유는_고객에게_그대로_보인다() {
        assertThat(assembler.toView(request(1L), Viewer.CUSTOMER).reason()).isEqualTo("플랫폼 오류");
    }

    // 저장 없이 id만 넣은 요청 (DB가 정하는 id를 테스트용으로 직접 지정)
    private static RefundRequest request(long id) {
        RefundRequest request = RefundRequest.requestByCustomer(7L, null, 3L, RefundKind.INITIAL,
            "플랫폼 오류", "key-" + id, NOW);
        ReflectionTestUtils.setField(request, "id", id);
        return request;
    }
}
