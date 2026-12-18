package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.payment.refund.dto.RefundView;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import com.ragdesk.platform.payment.refund.service.RefundViewAssembler.Viewer;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Base64;
import java.util.List;

// 환불 목록(운영자)·상세 조회(고객·운영자), 고객 취소 (#31, API-07-02·03·04)
// 소유권 불일치는 404, 역할 불일치는 403 (상세설계 규칙)
// 취소 잠금 순서: bot → refund_request (반려와 같음)
@Service
public class RefundRequestService {

    static final int PAGE_SIZE = 30; // 07-02는 limit 요청 값 없음 → 고정 (#29 원장과 같음)

    private final AccountService accountService;
    private final ChatbotService chatbotService;
    private final RefundRequestRepository requestRepository;
    private final RefundLockSupport lockSupport;
    private final RefundViewAssembler assembler;
    private final Clock clock;
    private final GeneralTokenLotSupport generalTokenLots;

    public RefundRequestService(AccountService accountService, ChatbotService chatbotService,
                                RefundRequestRepository requestRepository, RefundLockSupport lockSupport,
                                RefundViewAssembler assembler, Clock clock, GeneralTokenLotSupport generalTokenLots) {
        this.accountService = accountService;
        this.chatbotService = chatbotService;
        this.requestRepository = requestRepository;
        this.lockSupport = lockSupport;
        this.assembler = assembler;
        this.clock = clock;
        this.generalTokenLots = generalTokenLots;
    }

    // 최신순 30건. 운영자(O08)만 — P0 고객 화면(C11·C12)은 목록을 쓰지 않음 (전체 내역 F-PAY-004는 P1)
    // cursor 형식 오류 → VALIDATION_FAILED (400)
    @Transactional(readOnly = true)
    public CursorPage<RefundView> list(LoginUser loginUser, String cursor, RefundStatus status, RefundKind kind) {
        if (loginUser.role() != Role.ADMIN) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN); // 고객 목록은 P1 범위 확인 후
        }
        accountService.requireActiveAdmin(loginUser);
        Long cursorId = cursor == null ? null : decode(cursor);

        // 1건 더 읽어서 다음 페이지가 있는지 판단
        List<RefundRequest> rows = requestRepository.findPage(status, kind, cursorId, Limit.of(PAGE_SIZE + 1));
        boolean hasMore = rows.size() > PAGE_SIZE;
        List<RefundRequest> page = rows.subList(0, Math.min(rows.size(), PAGE_SIZE));

        String nextCursor = hasMore ? encode(page.getLast().getId()) : null;
        return new CursorPage<>(assembler.toViews(page, Viewer.ADMIN), nextCursor);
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
        if (request.getKind() == RefundKind.GENERAL_TOKEN) {
            generalTokenLots.unlock(request); // 일반 토큰: 묶음 잠금만 풂 (챗봇 차단과 무관)
        } else {
            lockSupport.releaseBlockIfIdle(botId, refundId);
        }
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

    // cursor: 마지막 항목 id를 Base64url로 감싼 불투명 문자열 (#29 원장과 같은 형식)
    private static String encode(long id) {
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(Long.toString(id).getBytes(StandardCharsets.UTF_8));
    }

    private static long decode(String cursor) {
        try {
            long id = Long.parseLong(new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8));
            if (id < 1) {
                throw new IllegalArgumentException("invalid refund cursor");
            }
            return id;
        } catch (IllegalArgumentException e) { // NumberFormatException도 여기 포함
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
    }
}
