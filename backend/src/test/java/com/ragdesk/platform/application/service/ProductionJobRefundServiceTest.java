package com.ragdesk.platform.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.support.service.WorkEventSignalService;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

class ProductionJobRefundServiceTest {

    private static final long BOT_ID = 10L;
    private static final long JOB_ID = 20L;
    private static final long ROOM_ID = 30L;
    private static final long PAYMENT_ID = 40L;

    private final ChatbotService chatbotService = mock(ChatbotService.class);
    private final ProductionJobRepository jobs = mock(ProductionJobRepository.class);
    private final WorkEventSignalService signals = mock(WorkEventSignalService.class);
    private final ProductionJobRefundService service =
        new ProductionJobRefundService(chatbotService, jobs, signals);

    private ProductionJob job;

    @BeforeEach
    void setUp() {
        job = ProductionJob.createInitial(BOT_ID, ROOM_ID);
        ReflectionTestUtils.setField(job, "id", JOB_ID);
        job.recordPayment(PAYMENT_ID);
        when(jobs.findByIdForUpdate(JOB_ID)).thenReturn(Optional.of(job));
    }

    @Test
    void 환불_시작은_봇과_작업_순서로_잠그고_진행_슬롯을_유지한다() {
        service.startRefund(BOT_ID, JOB_ID, PAYMENT_ID);

        assertThat(job.getStatus()).isEqualTo(ProductionJobStatus.REFUNDING);
        assertThat(job.getOpenSlot()).isEqualTo(1);

        InOrder order = inOrder(chatbotService, jobs, signals);
        order.verify(chatbotService).lockBot(BOT_ID);
        order.verify(jobs).findByIdForUpdate(JOB_ID);
        order.verify(signals).appendWorkEventSignal(ROOM_ID, JOB_ID);
    }

    @Test
    void 환불_완료는_진행_슬롯을_해제하고_중복_호출은_신호를_추가하지_않는다() {
        service.startRefund(BOT_ID, JOB_ID, PAYMENT_ID);
        service.startRefund(BOT_ID, JOB_ID, PAYMENT_ID);

        service.completeRefund(BOT_ID, JOB_ID, PAYMENT_ID);
        service.completeRefund(BOT_ID, JOB_ID, PAYMENT_ID);

        assertThat(job.getStatus()).isEqualTo(ProductionJobStatus.REFUNDED);
        assertThat(job.getOpenSlot()).isNull();
        assertThat(job.getPaidPaymentId()).isEqualTo(PAYMENT_ID);
        verify(signals, times(2)).appendWorkEventSignal(ROOM_ID, JOB_ID);
    }

    @Test
    void 제작_완료된_작업은_REFUNDING으로_바꾸지_않는다() {
        job.complete();

        assertThatThrownBy(() -> service.startRefund(BOT_ID, JOB_ID, PAYMENT_ID))
            .isInstanceOf(BusinessException.class)
            .hasMessage(CommonErrorCode.INVALID_STATE.message());

        assertThat(job.getStatus()).isEqualTo(ProductionJobStatus.COMPLETED);
        verifyNoInteractions(signals);
    }

    @Test
    void 작업에_연결된_결제가_다르면_전이를_거절한다() {
        assertThatThrownBy(() -> service.startRefund(BOT_ID, JOB_ID, PAYMENT_ID + 1))
            .isInstanceOf(BusinessException.class)
            .hasMessage(CommonErrorCode.INVALID_STATE.message());

        assertThat(job.getStatus()).isEqualTo(ProductionJobStatus.PAID);
        verifyNoInteractions(signals);
    }

    @Test
    void 환불_시작_전에는_완료_전이를_거절한다() {
        assertThatThrownBy(() -> service.completeRefund(BOT_ID, JOB_ID, PAYMENT_ID))
            .isInstanceOf(BusinessException.class)
            .hasMessage(CommonErrorCode.INVALID_STATE.message());

        assertThat(job.getStatus()).isEqualTo(ProductionJobStatus.PAID);
        verifyNoInteractions(signals);
    }
}
