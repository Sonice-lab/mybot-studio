package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import com.ragdesk.platform.payment.refund.RefundErrorCode;
import com.ragdesk.platform.payment.refund.dto.RefundView;
import com.ragdesk.platform.payment.refund.entity.RefundItem;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.repository.RefundItemRepository;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import com.ragdesk.platform.payment.refund.service.RefundEligibilityService.PaymentFacts;
import com.ragdesk.platform.payment.refund.service.RefundViewAssembler.Viewer;
import com.ragdesk.platform.payment.service.PaymentRefundSupport;
import com.ragdesk.platform.payment.service.PaymentRefundSupport.RefundablePayment;
import com.ragdesk.platform.payment.refund.service.RefundEligibilityService.TokenFacts;
import com.ragdesk.platform.token.service.TokenLotRefundService.PaidLot;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 고객 환불 신청 (#31, API-07-01). 제작 결제는 최초 제작비 전액(INITIAL), 충전 결제는 일반 토큰 환불(#69)
// 순서: 챗봇 ID(잠금 없음) → 소유권(남의 결제 404) → 챗봇 잠금 → 결제 행 잠금(계약 A) → 자격 → 진행 중 환불(잠금 읽기) → 저장 → 환불 차단
// - 소유권을 잠금보다 먼저: 남의 챗봇 행을 잠가 버리는 일을 막음 (취소와 같음)
// - 잠근 뒤의 읽기는 모두 잠금 읽기: 처음 일반 조회 때 스냅샷이 생겨서, 일반 조회로는 그 뒤에 커밋된 다른 신청을 못 봄
@Service
public class RefundApplyService {

    private final AccountService accountService;
    private final ChatbotService chatbotService;
    private final PaymentRefundSupport paymentRefundSupport;
    private final RefundEligibilityService refundEligibilityService;
    private final RefundRequestRepository requestRepository;
    private final RefundItemRepository itemRepository;
    private final RefundViewAssembler assembler;
    private final Clock clock;
    private final GeneralTokenLotSupport generalTokenLots;
    private final NotificationService notificationService;

    public RefundApplyService(AccountService accountService, ChatbotService chatbotService,
                              PaymentRefundSupport paymentRefundSupport,
                              RefundEligibilityService refundEligibilityService,
                              RefundRequestRepository requestRepository,
                              RefundItemRepository itemRepository, RefundViewAssembler assembler, Clock clock, GeneralTokenLotSupport generalTokenLots,
                              NotificationService notificationService) {
        this.accountService = accountService;
        this.chatbotService = chatbotService;
        this.paymentRefundSupport = paymentRefundSupport;
        this.refundEligibilityService = refundEligibilityService;
        this.requestRepository = requestRepository;
        this.itemRepository = itemRepository;
        this.assembler = assembler;
        this.clock = clock;
        this.generalTokenLots = generalTokenLots;
        this.notificationService = notificationService;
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
        if ("TOKEN".equals(payment.orderKind())) {
            return applyGeneralToken(loginUser, workspaceId, payment, reason);
        }
        PaymentFacts facts = new PaymentFacts(
            payment.orderKind(),
            payment.status(),
            payment.amount(),
            payment.refundedAmount(),
            payment.jobKind(),
            payment.jobStatus()
        );

        // #31 환불 신청과 #39 결제 조회에 같은 자격 기준을 적용하기 위해
        // 기존 requireEligible()의 검증을 RefundEligibilityService로 옮겼다.
        // 신청 시에는 잠근 결제의 자격을 다시 판단하고,
        // 같은 챗봇의 신청 차단 여부는 findOpenForUpdate()로 확인한다.
        if (!refundEligibilityService.evaluate(facts, false).eligible()) {
            throw new BusinessException(RefundErrorCode.REFUND_NOT_ELIGIBLE);
        }
        if (!requestRepository.findOpenForUpdate(botId, RefundEligibilityService.CLOSED_STATUSES).isEmpty()) {
            throw new BusinessException(RefundErrorCode.REFUND_NOT_ELIGIBLE);
        }

        Instant now = clock.instant();
        RefundRequest request = requestRepository.save(RefundRequest.requestByCustomer(
            botId, payment.jobId(), loginUser.id(), RefundKind.INITIAL, reason.strip(),
            "CUSTOMER:" + UUID.randomUUID(), now));
        itemRepository.save(RefundItem.create(request.getId(), paymentId, payment.refundableAmount(),
            "refund:" + request.getId() + ":payment:" + paymentId, now));
        chatbotService.setRefundBlock(botId, true);
        notifyAdmins(request);
        return assembler.toView(request, Viewer.CUSTOMER);
    }

    // 일반 토큰 환불 (#69, F-REF-004). 챗봇·결제는 이미 잠금
    // → 충전 가능 상태 확인 → 묶음 잠금 읽기 → 미사용 확인 → 저장 → 묶음 잠금
    // 챗봇 차단(refund_block)은 켜지 않음: 그 묶음만 잠그고 다른 묶음은 계속 쓸 수 있음 (BR-REF-04)
    private RefundView applyGeneralToken(LoginUser loginUser, Long workspaceId, RefundablePayment payment,
                                         String reason) {
        long botId = payment.botId();
        // 이미 잠근 행이라 다시 기다리지 않음. 종료된 챗봇 → INVALID_STATE, 최초 환불 진행 중 → REFUND_BLOCKED (BR-REF-05)
        chatbotService.lockChargeableBot(botId, workspaceId);
        PaidLot lot = generalTokenLots.findLot(botId, payment.paymentId())
            .orElseThrow(() -> new BusinessException(RefundErrorCode.REFUND_NOT_ELIGIBLE));
        TokenFacts facts = new TokenFacts(payment.status(), payment.amount(), payment.refundedAmount(), false,
            lot.initialQty(), lot.available(), lot.reserved(), lot.used(), lot.refundLocked());
        if (!refundEligibilityService.evaluateToken(facts).eligible()) {
            throw new BusinessException(RefundErrorCode.REFUND_NOT_ELIGIBLE);
        }

        Instant now = clock.instant();
        RefundRequest request = requestRepository.save(RefundRequest.requestByCustomer(
            botId, null, loginUser.id(), RefundKind.GENERAL_TOKEN, reason.strip(),
            "CUSTOMER:" + UUID.randomUUID(), now));
        itemRepository.save(RefundItem.createForLot(request.getId(), payment.paymentId(), lot.lotId(),
            payment.amount(), lot.initialQty(), "refund:" + request.getId() + ":payment:" + payment.paymentId(), now));
        generalTokenLots.lock(botId, lot.lotId());
        notifyAdmins(request);
        return assembler.toView(request, Viewer.CUSTOMER);
    }

    // 운영자 전원에게 새 환불 신청 알림 (신청마다 1건). 같은 트랜잭션이라 신청이 롤백되면 알림도 남지 않음
    private void notifyAdmins(RefundRequest request) {
        notificationService.recordOnceForActiveAdmins(
            "REFUND_REQUESTED:refund:" + request.getId(),
            NotificationType.REFUND_REQUESTED,
            new NotificationTarget(NotificationTargetType.REFUND_REQUEST, request.getId()),
            "새 환불 신청이 접수되었습니다. (환불 #" + request.getId() + ")"
        );
    }
}
