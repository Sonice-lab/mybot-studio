package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import com.ragdesk.platform.payment.refund.dto.RefundView;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import com.ragdesk.platform.payment.refund.service.RefundViewAssembler.Viewer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

// 운영자 승인·반려 (#31, API-07-05·06). 운영자만
// 승인: 요청 행 잠금 → 재확인 → 기록만 (PG 실행은 별도)
// 반려: 챗봇 잠금 → 요청 행 잠금 → 재확인 → 반려 → 차단 해제(다른 진행 요청 없을 때) → 고객 알림
// 잠금 순서: bot → refund_request (상세설계 16장)
@Service
public class RefundReviewService {

    private static final int SUMMARY_REASON_MAX = 200;

    private final AccountService accountService;
    private final ChatbotService chatbotService;
    private final NotificationService notificationService;
    private final RefundRequestRepository requestRepository;
    private final RefundLockSupport lockSupport;
    private final RefundViewAssembler assembler;
    private final Clock clock;
    private final GeneralTokenLotSupport generalTokenLots;

    public RefundReviewService(AccountService accountService, ChatbotService chatbotService,
                               NotificationService notificationService, RefundRequestRepository requestRepository,
                               RefundLockSupport lockSupport, RefundViewAssembler assembler, Clock clock, GeneralTokenLotSupport generalTokenLots) {
        this.accountService = accountService;
        this.chatbotService = chatbotService;
        this.notificationService = notificationService;
        this.requestRepository = requestRepository;
        this.lockSupport = lockSupport;
        this.assembler = assembler;
        this.clock = clock;
        this.generalTokenLots = generalTokenLots;
    }

    @Transactional
    public RefundView approve(LoginUser loginUser, long refundId) {
        accountService.requireActiveAdmin(loginUser);
        // 일반 토큰(#69)은 묶음을 다시 확인하므로 잠금 순서(bot → refund_request → wallet → lot)를 지킴
        // 종류·챗봇 ID는 바뀌지 않는 값이라 잠금 없이 먼저 읽음
        RefundRequest snapshot = requestRepository.findById(refundId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        boolean generalToken = snapshot.getKind() == RefundKind.GENERAL_TOKEN;
        if (generalToken) {
            chatbotService.lockBot(snapshot.getBotId());
        }
        RefundRequest request = lockSupport.lock(refundId);
        if (!request.isRequested()) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        if (generalToken) {
            generalTokenLots.requireStillUnused(request); // 승인 재검증 (F-REF-004)
        }
        request.approve(loginUser.id(), clock.instant());
        return assembler.toView(request, Viewer.ADMIN);
    }

    @Transactional
    public RefundView reject(LoginUser loginUser, long refundId, String reason) {
        accountService.requireActiveAdmin(loginUser);
        // 잠금 순서(bot → refund_request)를 지키려고 챗봇 ID만 먼저 읽음
        long botId = requestRepository.findById(refundId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND))
            .getBotId();
        chatbotService.lockBot(botId);
        RefundRequest request = lockSupport.lock(refundId);
        if (!request.isRejectable()) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        request.reject(clock.instant());
        if (request.getKind() == RefundKind.GENERAL_TOKEN) {
            generalTokenLots.unlock(request); // 일반 토큰: 묶음 잠금만 풂 (챗봇 차단과 무관)
        } else {
            lockSupport.releaseBlockIfIdle(botId, refundId);
        }
        if (request.getRequesterId() != null) {
            notificationService.recordOnce(request.getRequesterId(), "REFUND_REJECTED:refund:" + refundId,
                NotificationType.REFUND_RESULT, new NotificationTarget(NotificationTargetType.REFUND_REQUEST, refundId),
                "환불 요청이 반려되었습니다. 사유: " + shorten(reason));
        }
        return assembler.toView(request, Viewer.ADMIN);
    }

    private static String shorten(String reason) {
        String trimmed = reason.strip();
        return trimmed.length() <= SUMMARY_REASON_MAX ? trimmed : trimmed.substring(0, SUMMARY_REASON_MAX) + "…";
    }
}
