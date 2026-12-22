package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.payment.refund.dto.RefundItemView;
import com.ragdesk.platform.payment.refund.entity.RefundItem;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.repository.RefundItemRepository;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import com.ragdesk.platform.payment.refund.service.RefundViewAssembler.Viewer;
import org.springframework.stereotype.Service;

// 운영자 환불 대조 (#69, API-07-07)
// 트랜잭션을 붙이지 않음: 안에서 PG를 조회하는 RefundReconcileFacade가 트랜잭션 밖이어야 함 (NEVER)
@Service
public class RefundReconcileService {

    private final AccountService accountService;
    private final RefundReconcileFacade reconcileFacade;
    private final RefundItemRepository itemRepository;
    private final RefundRequestRepository requestRepository;
    private final RefundViewAssembler viewAssembler;

    public RefundReconcileService(AccountService accountService, RefundReconcileFacade reconcileFacade,
                                  RefundItemRepository itemRepository, RefundRequestRepository requestRepository,
                                  RefundViewAssembler viewAssembler) {
        this.accountService = accountService;
        this.reconcileFacade = reconcileFacade;
        this.itemRepository = itemRepository;
        this.requestRepository = requestRepository;
        this.viewAssembler = viewAssembler;
    }

    // 불명·멈춘 항목만 (아니면 409). PG 결과가 아직 애매하면 바뀌지 않은 항목을 그대로 돌려줌
    public RefundItemView reconcile(LoginUser loginUser, long itemId) {
        accountService.requireActiveAdmin(loginUser);
        if (reconcileFacade.reconcile(itemId) == RefundReconcileFacade.Result.NOT_TARGET) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        RefundItem item = itemRepository.findById(itemId).orElseThrow();
        RefundRequest request = requestRepository.findById(item.getRefundId()).orElseThrow();
        return viewAssembler.toItemView(request, item, Viewer.ADMIN);
    }
}
