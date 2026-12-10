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
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

// DB 없이 assembler만 확인: 목록 변환에서 항목 조회가 한 번만 일어나는지 (N+1 방지)
class RefundViewAssemblerTest {

    private static final Instant NOW = Instant.parse("2026-12-10T03:00:00Z");

    private final RefundItemRepository itemRepository = mock(RefundItemRepository.class);
    private final RefundViewAssembler assembler = new RefundViewAssembler(itemRepository);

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

    // 저장 없이 id만 넣은 요청 (DB가 정하는 id를 테스트용으로 직접 지정)
    private static RefundRequest request(long id) {
        RefundRequest request = RefundRequest.requestByCustomer(7L, null, 3L, RefundKind.INITIAL,
            "플랫폼 오류", "key-" + id, NOW);
        ReflectionTestUtils.setField(request, "id", id);
        return request;
    }
}
