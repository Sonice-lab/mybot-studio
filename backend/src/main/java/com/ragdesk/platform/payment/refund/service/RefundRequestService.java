package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.payment.refund.dto.RefundView;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import com.ragdesk.platform.payment.refund.service.RefundViewAssembler.Viewer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

// 환불 상세 조회(고객·운영자), 고객 취소 (#31, API-07-03·04)
// 소유권 불일치는 404, 역할 불일치는 403 (상세설계 규칙)
// 취소 잠금 순서: bot → refund_request (반려와 같음)
@Service
public class RefundRequestService {

    private final AccountService accountService;
    private final ChatbotService chatbotService;
    private final RefundRequestRepository requestRepository;
    private final RefundLockSupport lockSupport;
    private final RefundViewAssembler assembler;
    private final Clock clock;

    public RefundRequestService(AccountService accountService, ChatbotService chatbotService,
                                RefundRequestRepository requestRepository, RefundLockSupport lockSupport,
                                RefundViewAssembler assembler, Clock clock) {
        this.accountService = accountService;
        this.chatbotService = chatbotService;
        this.requestRepository = requestRepository;
        this.lockSupport = lockSupport;
        this.assembler = assembler;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public RefundView get(LoginUser loginUser, long refundId) {
        if (loginUser.role() == Role.ADMIN) {
            accountService.requireActiveAdmin(loginUser);
            return assembler.toView(find(refundId), Viewer.ADMIN);
        }
        RefundRequest request = find(refundId);
        requireOwner(loginUser, request.getBotId());
        return assembler.toView(request, Viewer.CUSTOMER);
    }

    @Transactional
    public RefundView cancel(LoginUser loginUser, long refundId) {
        if (loginUser.role() != Role.CLIENT) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }
        // 주인 확인을 잠금보다 먼저: 남의 챗봇 행을 잠가 버리는 일을 막음
        long botId = find(refundId).getBotId();
        requireOwner(loginUser, botId);

        chatbotService.lockBot(botId);
        RefundRequest request = lockSupport.lock(refundId);
        if (!request.isCancelable()) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        request.cancel(clock.instant());
        lockSupport.releaseBlockIfIdle(botId, refundId);
        return assembler.toView(request, Viewer.CUSTOMER);
    }

    private RefundRequest find(long refundId) {
        return requestRepository.findById(refundId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    // 소유권만 확인 (없거나 남의 챗봇 → 404). 상태는 보지 않음 — ChatbotService 계약
    // 인자 순서 주의: (botId, workspaceId). 둘 다 Long이라 바뀌어도 컴파일 오류가 안 남
    private void requireOwner(LoginUser loginUser, long botId) {
        Long workspaceId = accountService.requireWorkspace(loginUser);
        chatbotService.requireOwnedBot(botId, workspaceId);
    }
}
