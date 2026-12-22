package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.payment.refund.RefundErrorCode;
import com.ragdesk.platform.payment.refund.entity.RefundItem;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.repository.RefundItemRepository;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import com.ragdesk.platform.payment.service.PaymentRefundSupport;
import com.ragdesk.platform.payment.service.PaymentRefundSupport.RefundablePayment;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 다른 모듈이 환불 요청을 자동 등록·철회하는 계약 (#69). 제작 불가 판정 #80, 지연 결제 #75에서 호출한다.
 *
 * <p>모두 호출자 트랜잭션 안에서만 쓴다 (MANDATORY). 호출자가 bot을 먼저 잠근 뒤 호출한다
 * (팀 잠금 순서: bot → production_job → payment → refund_request).
 * 자동 등록 건은 REQUESTED·신청자 없음으로 만들고, 고객 취소·운영자 반려는 할 수 없다. PG 실행은 운영자 승인 후.
 * 알림은 보내지 않는다: 등록 안내는 호출자(#80 상담방 안내, #75 운영자 알림), 환불 결과 알림은 실행 쪽이 맡는다.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class RefundAutoRegistrationService {

    private static final String LATE_PAYMENT_REASON = "유효시간이 지난 뒤 승인된 결제 (지연 결제)";

    private final ChatbotService chatbotService;
    private final PaymentRefundSupport paymentRefundSupport;
    private final RefundRequestRepository requestRepository;
    private final RefundItemRepository itemRepository;
    private final RefundLockSupport lockSupport;
    private final Clock clock;

    RefundAutoRegistrationService(ChatbotService chatbotService, PaymentRefundSupport paymentRefundSupport,
                                  RefundRequestRepository requestRepository, RefundItemRepository itemRepository,
                                  RefundLockSupport lockSupport, Clock clock) {
        this.chatbotService = chatbotService;
        this.paymentRefundSupport = paymentRefundSupport;
        this.requestRepository = requestRepository;
        this.itemRepository = itemRepository;
        this.lockSupport = lockSupport;
        this.clock = clock;
    }

    /**
     * 제작 불가 판정 (#80). 같은 작업·같은 판정 회차로 이미 등록됐으면 새로 만들지 않고 기존 ID를 돌려준다.
     *
     * <p>작업이 최초 제작이면 INITIAL로 등록하고 refund_block을 켠다. 교체면 REPLACEMENT로 등록하고 켜지 않는다 (기존 챗봇 유지).
     *
     * @param round production_jobs.impossible_round. 판정 철회 후 다시 판정하면 새 회차로 새 요청을 만든다
     * @throws BusinessException REFUND_NOT_ELIGIBLE: 그 작업의 제작 결제가 아니거나, PAID가 아니거나, 이미 환불됨
     */
    public long registerImpossible(long botId, long jobId, int round, long paymentId, String reason) {
        RefundablePayment payment = lockPayment(paymentId); // 결제 행을 요청 행보다 먼저 (상세설계 16장)
        String requestKey = impossibleKey(jobId, round);
        Optional<RefundRequest> existing = requestRepository.findByRequestKeyForUpdate(requestKey);
        if (existing.isPresent()) {
            return existing.get().getId(); // 이미 등록: 그 뒤 환불이 끝났어도 기존 ID
        }

        requireUnrefunded(botId, payment);
        if (!"PRODUCTION".equals(payment.orderKind()) || payment.jobId() == null || payment.jobId() != jobId) {
            throw new BusinessException(RefundErrorCode.REFUND_NOT_ELIGIBLE);
        }
        RefundKind kind = switch (payment.jobKind()) {
            case "INITIAL" -> RefundKind.INITIAL;
            case "REPLACEMENT" -> RefundKind.REPLACEMENT;
            default -> throw new BusinessException(RefundErrorCode.REFUND_NOT_ELIGIBLE);
        };

        long refundId = save(botId, jobId, kind, reason.strip(), requestKey, payment);
        if (kind == RefundKind.INITIAL) {
            chatbotService.setRefundBlock(botId, true); // 최초 환불 접수 즉시 차단 (BR-REF-05)
        }
        return refundId;
    }

    /**
     * 제작 불가 판정 철회 (#80). PG 시작 전에만 요청을 WITHDRAWN으로 끝낸다.
     * 최초 제작이고 같은 챗봇에 다른 진행 중 환불이 없으면 refund_block을 끈다.
     *
     * @throws BusinessException RESOURCE_NOT_FOUND: 그 회차로 등록된 요청 없음 / INVALID_STATE: PG 시작됨 또는 이미 종료
     */
    public void withdrawImpossible(long botId, long jobId, int round) {
        RefundRequest request = requestRepository.findByRequestKeyForUpdate(impossibleKey(jobId, round))
            .filter(found -> found.getBotId() == botId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        if (!request.isWithdrawable()) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        request.withdraw(clock.instant());
        if (request.getKind() == RefundKind.INITIAL) {
            lockSupport.releaseBlockIfIdle(botId, request.getId());
        }
    }

    /**
     * 지연 결제 (#75). 같은 결제로 이미 등록됐으면 기존 ID를 돌려준다 (같은 웹훅 2번 → 1건).
     * 호출자가 주문을 LATE_PAID로 기록한 트랜잭션에서 호출한다. refund_block은 켜지 않는다
     * (같은 작업·챗봇의 새 주문 차단은 #75의 미환불 LATE_PAID 검사가 맡음).
     *
     * @param jobId 제작 주문이면 그 작업 ID, 충전 주문이면 null
     * @throws BusinessException REFUND_NOT_ELIGIBLE: 다른 챗봇의 결제이거나, PAID가 아니거나, 이미 환불됨
     */
    public long registerLatePayment(long botId, Long jobId, long paymentId) {
        RefundablePayment payment = lockPayment(paymentId); // 결제 행을 요청 행보다 먼저 (상세설계 16장)
        String requestKey = "AUTO:LATE:payment:" + paymentId;
        Optional<RefundRequest> existing = requestRepository.findByRequestKeyForUpdate(requestKey);
        if (existing.isPresent()) {
            return existing.get().getId();
        }
        requireUnrefunded(botId, payment);
        return save(botId, jobId, RefundKind.LATE_PAYMENT, LATE_PAYMENT_REASON, requestKey, payment);
    }

    // 계약 A로 결제 행을 잠금 (요청 행보다 먼저). 없는 결제면 등록 대상 아님
    private RefundablePayment lockPayment(long paymentId) {
        return paymentRefundSupport.findRefundablePayment(paymentId)
            .orElseThrow(() -> new BusinessException(RefundErrorCode.REFUND_NOT_ELIGIBLE));
    }

    // 잠근 결제의 최신 값 확인: 같은 챗봇, PAID, 아직 한 푼도 환불 안 됨
    private static void requireUnrefunded(long botId, RefundablePayment payment) {
        if (payment.botId() != botId || !"PAID".equals(payment.status()) || payment.refundedAmount() != 0) {
            throw new BusinessException(RefundErrorCode.REFUND_NOT_ELIGIBLE);
        }
    }

    private long save(long botId, Long jobId, RefundKind kind, String reason, String requestKey,
                      RefundablePayment payment) {
        Instant now = clock.instant();
        RefundRequest request = requestRepository.save(
            RefundRequest.requestBySystem(botId, jobId, kind, reason, requestKey, now));
        itemRepository.save(RefundItem.create(request.getId(), payment.paymentId(), payment.amount(),
            "refund:" + request.getId() + ":payment:" + payment.paymentId(), now));
        return request.getId();
    }

    private static String impossibleKey(long jobId, int round) {
        return "AUTO:IMPOSSIBLE:job:" + jobId + ":round:" + round;
    }
}
