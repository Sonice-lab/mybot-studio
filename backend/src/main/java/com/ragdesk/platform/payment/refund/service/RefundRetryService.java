package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.payment.refund.dto.RefundItemView;
import com.ragdesk.platform.payment.refund.entity.RefundItem;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.repository.RefundItemRepository;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import com.ragdesk.platform.payment.refund.service.RefundViewAssembler.Viewer;
import org.springframework.stereotype.Service;

// 운영자 환불 항목 재시도 (#69, API-07-08)
// 트랜잭션을 붙이지 않음: 안에서 PG를 부르는 RefundExecutionFacade가 트랜잭션 밖이어야 함 (NEVER)
@Service
public class RefundRetryService {

    private final AccountService accountService;
    private final RefundExecutionFacade executionFacade;
    private final RefundItemRepository itemRepository;
    private final RefundRequestRepository requestRepository;
    private final RefundViewAssembler viewAssembler;

    public RefundRetryService(AccountService accountService, RefundExecutionFacade executionFacade,
                              RefundItemRepository itemRepository, RefundRequestRepository requestRepository,
                              RefundViewAssembler viewAssembler) {
        this.accountService = accountService;
        this.executionFacade = executionFacade;
        this.itemRepository = itemRepository;
        this.requestRepository = requestRepository;
        this.viewAssembler = viewAssembler;
    }

    public RefundItemView retry(LoginUser loginUser, long itemId) {
        accountService.requireActiveAdmin(loginUser);
        executionFacade.retry(itemId);
        RefundItem item = itemRepository.findById(itemId).orElseThrow();
        RefundRequest request = requestRepository.findById(item.getRefundId()).orElseThrow();
        return viewAssembler.toItemView(request, item, Viewer.ADMIN);
    }
}
