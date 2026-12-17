package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.payment.refund.RefundErrorCode;
import com.ragdesk.platform.payment.refund.dto.RefundView;
import com.ragdesk.platform.payment.refund.entity.RefundItem;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.payment.refund.repository.RefundItemRepository;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import com.ragdesk.platform.payment.refund.service.RefundViewAssembler.Viewer;
import com.ragdesk.platform.payment.service.PaymentRefundSupport;
import com.ragdesk.platform.payment.service.PaymentRefundSupport.RefundablePayment;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 고객 환불 신청 (#31, API-07-01). 1차는 최초 제작비 전액(INITIAL)만
// 순서: 챗봇 ID(잠금 없음) → 소유권(남의 결제 404) → 챗봇 잠금 → 결제 행 잠금(계약 A) → 자격 → 진행 중 환불(잠금 읽기) → 저장 → 환불 차단
// - 소유권을 잠금보다 먼저: 남의 챗봇 행을 잠가 버리는 일을 막음 (취소와 같음)
// - 잠근 뒤의 읽기는 모두 잠금 읽기: 처음 일반 조회 때 스냅샷이 생겨서, 일반 조회로는 그 뒤에 커밋된 다른 신청을 못 봄
@Service
public class RefundApplyService {

    // 진행 중이 아닌 상태 = 차단을 풀어 주는 상태 (반려·취소·철회). 1차는 FAILED도 차단을 유지하므로 진행 중으로 봄
    private static final List<RefundStatus> CLOSED =
        Arrays.stream(RefundStatus.values()).filter(RefundStatus::releasesBlock).toList();

    private final AccountService accountService;
    private final ChatbotService chatbotService;
    private final PaymentRefundSupport paymentRefundSupport;
    private final RefundRequestRepository requestRepository;
    private final RefundItemRepository itemRepository;
    private final RefundViewAssembler assembler;
    private final Clock clock;

    public RefundApplyService(AccountService accountService, ChatbotService chatbotService,
                              PaymentRefundSupport paymentRefundSupport, RefundRequestRepository requestRepository,
                              RefundItemRepository itemRepository, RefundViewAssembler assembler, Clock clock) {
        this.accountService = accountService;
        this.chatbotService = chatbotService;
        this.paymentRefundSupport = paymentRefundSupport;
        this.requestRepository = requestRepository;
        this.itemRepository = itemRepository;
        this.assembler = assembler;
        this.clock = clock;
    }

    @Transactional
    public RefundView apply(LoginUser loginUser, long paymentId, String reason) {
        if (loginUser.role() != Role.CLIENT) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }
        Long workspaceId = accountService.requireWorkspace(loginUser);
        long botId = paymentRefundSupport.findBotId(paymentId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        chatbotService.requireOwnedBot(botId, workspaceId);

        chatbotService.lockBot(botId);
        RefundablePayment payment = paymentRefundSupport.findRefundablePayment(paymentId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        requireEligible(payment);
        if (!requestRepository.findOpenForUpdate(botId, CLOSED).isEmpty()) {
            throw new BusinessException(RefundErrorCode.REFUND_NOT_ELIGIBLE);
        }

        Instant now = clock.instant();
        RefundRequest request = requestRepository.save(RefundRequest.requestByCustomer(
            botId, payment.jobId(), loginUser.id(), RefundKind.INITIAL, reason.strip(),
            "CUSTOMER:" + UUID.randomUUID(), now));
        itemRepository.save(RefundItem.create(request.getId(), paymentId, payment.refundableAmount(),
            "refund:" + request.getId() + ":payment:" + paymentId, now));
        chatbotService.setRefundBlock(botId, true);
        return assembler.toView(request, Viewer.CUSTOMER);
    }

    // 1차 자격: 최초 제작 결제이고, 그 제작이 완료됐고, 아직 환불된 금액이 없음
    // 완료 전 제작 불가 자동 환불은 P1 #80, 충전·교체 환불은 P1 #69
    private static void requireEligible(RefundablePayment payment) {
        boolean eligible = "PRODUCTION".equals(payment.orderKind())
            && "PAID".equals(payment.status())
            && "INITIAL".equals(payment.jobKind())
            && "COMPLETED".equals(payment.jobStatus())
            && payment.refundedAmount() == 0;
        if (!eligible) {
            throw new BusinessException(RefundErrorCode.REFUND_NOT_ELIGIBLE);
        }
    }
}
