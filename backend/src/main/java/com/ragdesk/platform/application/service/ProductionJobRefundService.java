package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.support.service.WorkEventSignalService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * #31 환불 처리에서 호출하는 제작 작업 상태 전이 계약.
 *
 * <p>환불 대상 선정과 PG 결과 확인은 #31 호출자가 담당한다.
 * 이 서비스는 호출자의 쓰기 트랜잭션에 참여하며 bot → production_job 순서로 잠근다.
 * 호출자는 payment·refund_request·refund_item의 쓰기 잠금을 얻기 전에 호출한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class ProductionJobRefundService {

    private final ChatbotService chatbotService;
    private final ProductionJobRepository productionJobRepository;
    private final WorkEventSignalService workEventSignalService;

    /**
     * PG 환불 실행 시작 트랜잭션에서, 해당 결제가 연결된 제작 작업을 REFUNDING으로 바꾼다.
     *
     * <p>동일 작업과 결제가 이미 REFUNDING이면 상태 변경과 신호 등록을 생략한다.
     * 호출자는 이 트랜잭션을 커밋한 뒤 PG 환불 API를 호출한다.
     *
     * @param botId 환불 대상 챗봇 ID
     * @param jobId 상태를 변경할 제작 작업 ID
     * @param paymentId 작업의 paid_payment_id와 일치해야 하는 내부 결제 ID
     */
    public void startRefund(long botId, long jobId, long paymentId) {
        ProductionJob job = lockPaidJob(botId, jobId, paymentId);

        if (job.getStatus() == ProductionJobStatus.REFUNDING) {
            return;
        }

        JobTransitionPolicy.requireRefundStart(job.getStatus());
        job.changeStatus(ProductionJobStatus.REFUNDING);
        workEventSignalService.appendWorkEventSignal(job.getRoomId(), job.getId());
    }

    /**
     * PG 성공을 확인한 제작 결제의 전액 환불을 반영하는 트랜잭션에서 호출한다.
     *
     * <p>REFUNDING 작업을 REFUNDED로 바꾸고 진행 슬롯을 해제한다.
     * 동일 작업과 결제가 이미 REFUNDED이면 상태 변경과 신호 등록을 생략한다.
     * 결제 환불액 갱신과 함께 커밋되며, 호출자 트랜잭션이 롤백되면 함께 되돌아간다.
     *
     * @param botId 환불 대상 챗봇 ID
     * @param jobId 상태를 변경할 제작 작업 ID
     * @param paymentId 작업의 paid_payment_id와 일치해야 하는 내부 결제 ID
     */
    public void completeRefund(long botId, long jobId, long paymentId) {
        ProductionJob job = lockPaidJob(botId, jobId, paymentId);

        if (job.getStatus() == ProductionJobStatus.REFUNDED) {
            return;
        }

        JobTransitionPolicy.requireRefundCompletion(job.getStatus());
        job.completeRefund();
        workEventSignalService.appendWorkEventSignal(job.getRoomId(), job.getId());
    }

    private ProductionJob lockPaidJob(long botId, long jobId, long paymentId) {
        chatbotService.lockBot(botId);

        ProductionJob job = productionJobRepository.findByIdForUpdate(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        if (!Long.valueOf(botId).equals(job.getBotId())
            || !Long.valueOf(paymentId).equals(job.getPaidPaymentId())) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        return job;
    }
}
