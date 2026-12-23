package com.ragdesk.platform.account.service;

import com.ragdesk.platform.account.dto.WithdrawalEligibilityView;
import com.ragdesk.platform.account.dto.WithdrawalEligibilityView.Blocker;
import com.ragdesk.platform.account.dto.WithdrawalEligibilityView.ForfeitSummary;
import com.ragdesk.platform.application.service.ProductionJobQueryService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.payment.refund.service.RefundEligibilityService;
import com.ragdesk.platform.payment.service.PaymentOrderQueryService;
import com.ragdesk.platform.token.entity.TokenLotKind;
import com.ragdesk.platform.token.service.LotSummary;
import com.ragdesk.platform.token.service.TokenWalletQueryService;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// 탈퇴 조건 확인 (#70, API-02-08, BR-ACC-02). 잠그지 않는 조회: 실제 탈퇴(API-02-09)에서 잠근 뒤 다시 확인
// 막는 조건: 진행 중 제작 · 끝나지 않은 환불 · 결과 미확정 충전 주문 · 환불 가능한 충전 건 · 최초 환불 정산 대기 충전 건
// 포기 대상: 기본 묶음의 남은 수량 + 일부 사용한 유료 묶음의 남은 수량 (환불 중으로 잠긴 묶음은 제외)
@Service
public class WithdrawalEligibilityService {

    private final AccountService accountService;
    private final ChatbotService chatbotService;
    private final ProductionJobQueryService productionJobQueryService;
    private final RefundEligibilityService refundEligibilityService;
    private final PaymentOrderQueryService paymentOrderQueryService;
    private final TokenWalletQueryService tokenWalletQueryService;

    public WithdrawalEligibilityService(AccountService accountService, ChatbotService chatbotService,
                                        ProductionJobQueryService productionJobQueryService,
                                        RefundEligibilityService refundEligibilityService,
                                        PaymentOrderQueryService paymentOrderQueryService,
                                        TokenWalletQueryService tokenWalletQueryService) {
        this.accountService = accountService;
        this.chatbotService = chatbotService;
        this.productionJobQueryService = productionJobQueryService;
        this.refundEligibilityService = refundEligibilityService;
        this.paymentOrderQueryService = paymentOrderQueryService;
        this.tokenWalletQueryService = tokenWalletQueryService;
    }

    // API-02-08. 고객만 (운영자는 requireWorkspace가 403). 탈퇴 신청 상태도 조회 가능
    @Transactional(readOnly = true)
    public WithdrawalEligibilityView check(LoginUser loginUser) {
        return evaluate(accountService.requireWorkspace(loginUser));
    }

    // 조건 판단 본체. 탈퇴 API(WithdrawalTx)가 워크스페이스·회원·챗봇을 잠근 뒤 같은 트랜잭션에서도 부름
    // 호출자 트랜잭션 안에서만 (check()의 트랜잭션 또는 WithdrawalTx의 트랜잭션)
    @Transactional(propagation = Propagation.MANDATORY)
    public WithdrawalEligibilityView evaluate(Long workspaceId) {
        List<Long> botIds = chatbotService.findOwnedBotIds(workspaceId);

        List<Blocker> blockers = new ArrayList<>();
        for (Long jobId : productionJobQueryService.findOpenJobIds(workspaceId)) {
            blockers.add(new Blocker("OPEN_JOB", null, Long.toString(jobId))); // 작업 링크는 챗봇 ID가 필요 없음
        }
        for (var refund : refundEligibilityService.findUnfinishedRefunds(botIds)) {
            blockers.add(new Blocker("OPEN_REFUND", Long.toString(refund.botId()), Long.toString(refund.refundId())));
        }
        // 결과가 확정되지 않은 충전: 성공하면 새 토큰이 생기므로 결과가 나올 때까지 탈퇴 보류
        for (var order : paymentOrderQueryService.findUnsettledTokenOrders(botIds)) {
            blockers.add(new Blocker("PENDING_CHARGE", Long.toString(order.botId()), Long.toString(order.orderId())));
        }

        // 최초 환불로 종료된 챗봇의 남은 충전 토큰: 최초 환불 정산(충전 결제 전액 환불, #69) 대상이라 포기도 일반 환불도 아님
        Set<Long> initialRefundedBotIds = refundEligibilityService.findInitialRefundedBotIds(botIds);

        long basicTokens = 0;
        long paidTokens = 0;
        for (LotSummary lot : tokenWalletQueryService.findLotSummaries(botIds)) {
            if (lot.refundLocked()) {
                continue; // 환불 진행 중인 묶음: OPEN_REFUND로 이미 막힘, 포기 대상 아님
            }
            if (lot.kind() == TokenLotKind.PAID && lot.available() > 0
                && initialRefundedBotIds.contains(lot.botId())) {
                blockers.add(new Blocker("SETTLEMENT_PENDING", Long.toString(lot.botId()),
                    Long.toString(lot.paymentId())));
            } else if (lot.isRefundableCharge()) {
                blockers.add(new Blocker("REFUNDABLE_CHARGE", Long.toString(lot.botId()),
                    Long.toString(lot.paymentId())));
            } else if (lot.kind() == TokenLotKind.BASIC) {
                basicTokens += lot.available();
            } else {
                paidTokens += lot.available();
            }
        }
        return new WithdrawalEligibilityView(blockers.isEmpty(), blockers,
            new ForfeitSummary(basicTokens, paidTokens));
    }
}
