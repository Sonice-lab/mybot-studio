package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.application.service.ProductionJobRefundService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import com.ragdesk.platform.payment.refund.entity.RefundAttempt;
import com.ragdesk.platform.payment.refund.entity.RefundExecutionStatus;
import com.ragdesk.platform.payment.refund.entity.RefundItem;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.payment.refund.repository.RefundAttemptRepository;
import com.ragdesk.platform.payment.refund.repository.RefundItemRepository;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import com.ragdesk.platform.payment.service.PaymentRefundSupport;
import com.ragdesk.platform.payment.service.PaymentRefundSupport.RefundablePayment;
import com.ragdesk.platform.token.entity.TokenLotKind;
import com.ragdesk.platform.token.service.LotSummary;
import com.ragdesk.platform.token.service.TokenLotRefundService;
import com.ragdesk.platform.token.service.TokenLotRefundService.PaidLot;
import com.ragdesk.platform.token.service.TokenWalletQueryService;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

// 환불 PG 실행의 트랜잭션들 (#31 4차, #69 최초 환불 정산·자동 등록 실행). PG 호출은 이 사이, 트랜잭션 밖에서 (RefundExecutionFacade)
// TX A start(시작 + 최초 환불 정산 항목 확정) → 항목마다 PG → TX B finishItem(항목 결과) → TX C complete(요청 결과)
// 잠금 순서: bot → production_job → payment(결제 ID 순) → refund_request → wallet → lot (상세설계 16장)
// 유형별:
//   최초(고객 신청, 작업 COMPLETED): 정산 포함, 작업은 제작 이력으로 유지, 완료 시 챗봇 종료
//   최초(제작 불가 자동 등록, 작업 IMPOSSIBLE): 계약 B로 작업 REFUNDING → 제작비 성공 시 REFUNDED, 완료 시 챗봇 종료
//   지연 결제(자동 등록): 그 결제 1건만 전액. 정산·작업·챗봇 변경 없음
//   교체: 아직 지원하지 않음 (교체 기능 없음)
// 재시도(#69): startRetry(확정 실패 항목 1건) → PG → finishItem → complete. 불명 항목은 대조로 정리 (재호출 금지)
// 대조(#69): findReconcileTarget → PG 조회(Facade) → resolveItem → complete. PG를 다시 부르지 않음
// 자동 등록 건의 결과 알림은 워크스페이스 주인에게
@Component
public class RefundExecutionTx {

    private final ChatbotService chatbotService;
    private final PaymentRefundSupport paymentRefundSupport;
    private final NotificationService notificationService;
    private final RefundRequestRepository requestRepository;
    private final RefundItemRepository itemRepository;
    private final RefundAttemptRepository attemptRepository;
    private final RefundLockSupport lockSupport;
    private final Clock clock;
    private final TokenLotRefundService tokenLotRefundService;
    private final TokenWalletQueryService tokenWalletQueryService;
    private final GeneralTokenLotSupport generalTokenLots;
    private final ProductionJobRefundService productionJobRefundService;
    private final AccountService accountService;

    RefundExecutionTx(ChatbotService chatbotService, PaymentRefundSupport paymentRefundSupport,
                      NotificationService notificationService, RefundRequestRepository requestRepository,
                      RefundItemRepository itemRepository, RefundAttemptRepository attemptRepository,
                      RefundLockSupport lockSupport, Clock clock, TokenLotRefundService tokenLotRefundService,
                      TokenWalletQueryService tokenWalletQueryService, GeneralTokenLotSupport generalTokenLots,
                      ProductionJobRefundService productionJobRefundService, AccountService accountService) {
        this.chatbotService = chatbotService;
        this.paymentRefundSupport = paymentRefundSupport;
        this.notificationService = notificationService;
        this.requestRepository = requestRepository;
        this.itemRepository = itemRepository;
        this.attemptRepository = attemptRepository;
        this.lockSupport = lockSupport;
        this.clock = clock;
        this.tokenLotRefundService = tokenLotRefundService;
        this.tokenWalletQueryService = tokenWalletQueryService;
        this.generalTokenLots = generalTokenLots;
        this.productionJobRefundService = productionJobRefundService;
        this.accountService = accountService;
    }

    // TX A: 실행 시작. 다른 실행이 먼저 시작했거나, 실행할 상태가 아니거나, 정리되지 않은 예약이 있으면 비어 있음
    // 비어 있을 때는 아무것도 바꾸지 않음 → 다음 실행 주기에 다시 시도
    @Transactional
    public Optional<ExecutionPlan> start(long refundId) {
        // ① 바뀌지 않는 값(bot ID·종류·작업 ID)만 잠금 없이 읽음 — 잠금 순서를 지키려고
        RefundRequest snapshot = requestRepository.findById(refundId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        if (!snapshot.isExecutable()) {
            return Optional.empty();
        }
        if (snapshot.getKind() == RefundKind.REPLACEMENT) {
            // 교체 기능이 아직 없음 → 승인 상태로 남기고 Runner 로그로 확인
            throw new IllegalStateException("교체 환불 실행은 아직 지원하지 않음: refund " + refundId);
        }
        long botId = snapshot.getBotId();
        // 제작 불가로 자동 등록된 최초 환불: 작업이 끝나지 않았으므로 작업도 환불 상태로 바꿈 (계약 B)
        Long refundingJobId = isImpossibleRefund(snapshot) ? snapshot.getJobId() : null;

        // ② 챗봇 → (작업) 잠금. 결제 ID는 바뀌지 않는 값이라 잠금 없이 ID만 먼저 읽음
        chatbotService.lockBot(botId);
        long appliedPaymentId = singleAppliedPaymentId(refundId);
        if (refundingJobId != null) {
            productionJobRefundService.startRefund(botId, refundingJobId, appliedPaymentId); // 계약 B: 결제·요청 행보다 먼저
        }

        // ③ 결제 행을 ID 순으로 한 번에 잠금 (계약 A): 신청 결제 + 최초 환불이면 정산 대상 충전 결제
        TreeSet<Long> paymentIds = new TreeSet<>();
        paymentIds.add(appliedPaymentId);
        if (snapshot.getKind() == RefundKind.INITIAL) {
            paymentIds.addAll(paidLotPaymentIds(botId));
        }
        Map<Long, RefundablePayment> payments = new HashMap<>();
        for (long paymentId : paymentIds) {
            payments.put(paymentId, paymentRefundSupport.findRefundablePayment(paymentId)
                .orElseThrow(() -> new IllegalStateException("환불할 결제가 없음: " + paymentId)));
        }

        // ④ 요청 행 잠금 후 재확인: 동시에 다른 실행이 먼저 시작했으면 빠짐 → PG 두 번 호출 방지
        RefundRequest request = lockSupport.lock(refundId);
        if (!request.isExecutable()) {
            return skip(refundId, refundingJobId);
        }

        // ⑤ 신청 때 만든 항목(결제 1건) 재확인 — 결제 행은 ③에서 잠근 최신 값
        List<RefundItem> applied = itemRepository.findByRefundIdOrderByIdAsc(refundId);
        RefundItem appliedItem = applied.getFirst();
        RefundablePayment appliedPayment = payments.get(appliedItem.getPaymentId());
        if (appliedPayment.refundableAmount() != appliedItem.getAmount()) {
            throw new IllegalStateException("실행 조건과 다른 결제 금액: refund " + refundId);
        }

        Map<Long, String> pgPaymentIds = new HashMap<>();
        pgPaymentIds.put(appliedPayment.paymentId(), appliedPayment.pgPaymentId());
        List<Settlement> settlements = List.of();
        switch (request.getKind()) {
            case GENERAL_TOKEN -> generalTokenLots.requireStillUnused(request); // 묶음이 그대로 잠겨 있고 미사용
            case INITIAL -> {
                // 고객 신청은 제작 완료 후에만. 제작 불가 건은 방금 REFUNDING으로 바꾼 작업
                if (refundingJobId == null && !"COMPLETED".equals(appliedPayment.jobStatus())) {
                    throw new IllegalStateException("실행 조건과 다른 제작 결제: refund " + refundId);
                }
                // 최초 환불 정산: 남은 유료 토큰을 충전 건마다 비례 환불 (예약이 남아 있으면 다음에 다시)
                Optional<List<Settlement>> settled = settlePaidTokens(botId, payments);
                if (settled.isEmpty()) {
                    return skip(refundId, refundingJobId);
                }
                settlements = settled.get();
            }
            default -> {
                // LATE_PAYMENT: 그 결제 1건만 전액 (혜택이 지급되지 않은 결제라 정산·작업 변경 없음)
            }
        }

        // ⑥ 여기부터 쓰기: 정산 항목 추가·묶음 잠금 → 모든 항목 시작 기록 후 커밋 → 그 뒤에 PG 호출
        Instant now = clock.instant();
        List<RefundItem> items = new ArrayList<>(applied);
        for (Settlement settlement : settlements) {
            long paymentId = settlement.payment().paymentId();
            items.add(itemRepository.save(RefundItem.createForLot(refundId, paymentId, settlement.lot().lotId(),
                settlement.amount(), settlement.lot().available(), "refund:" + refundId + ":payment:" + paymentId,
                now)));
            tokenLotRefundService.lockLot(botId, settlement.lot().lotId());
            pgPaymentIds.put(paymentId, settlement.payment().pgPaymentId());
        }

        request.startExecution(now); // pg_started_at = 정산 확정·실행 시작 시점 (business-rules 3.1)
        List<ItemPlan> plans = new ArrayList<>();
        for (RefundItem item : items) {
            item.startProcessing(now);
            RefundAttempt attempt = attemptRepository.save(RefundAttempt.start(item.getId(), 1, now));
            plans.add(new ItemPlan(item.getId(), attempt.getId(), item.getPaymentId(),
                pgPaymentIds.get(item.getPaymentId()), item.getAmount(), item.getLotId()));
        }
        return Optional.of(new ExecutionPlan(refundId, botId, request.getRequesterId(), request.getKind(),
            refundingJobId, plans));
    }

    // 재시도 시작 (#69, API-07-08): 확정 실패한 항목 1건만 다시 PG에 보냄. 시도 번호 +1
    // 잠금 순서는 TX A와 같음: bot → payment → refund_request → (항목)
    // 성공·불명 항목, 일반 토큰 환불, 진행 중인 요청은 409 (불명은 대조 먼저: 돈이 두 번 나갈 수 있음)
    @Transactional
    public ExecutionPlan startRetry(long itemId) {
        // 바뀌지 않는 값(요청 ID·결제 ID·bot ID)만 잠금 없이 읽음
        long refundId = itemRepository.findRefundIdById(itemId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        long paymentId = itemRepository.findPaymentIdById(itemId).orElseThrow();
        long botId = requestRepository.findById(refundId).orElseThrow().getBotId();

        chatbotService.lockBot(botId);
        RefundablePayment payment = paymentRefundSupport.findRefundablePayment(paymentId)
            .orElseThrow(() -> new IllegalStateException("환불할 결제가 없음: " + paymentId));
        RefundRequest request = lockSupport.lock(refundId);
        RefundItem item = itemRepository.findByIdForUpdate(itemId).orElseThrow();
        if (!request.isRetryable() || item.getStatus() != RefundExecutionStatus.FAILED) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        if (payment.refundableAmount() < item.getAmount()) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE); // 그사이 다른 경로로 환불됨 → 운영자 확인
        }

        Instant now = clock.instant();
        request.restartExecution(now);
        item.retry(now);
        int nextAttempt = attemptRepository.findLastAttempt(item.getId()) + 1;
        RefundAttempt attempt = attemptRepository.save(RefundAttempt.start(item.getId(), nextAttempt, now));
        ItemPlan plan = new ItemPlan(item.getId(), attempt.getId(), item.getPaymentId(), payment.pgPaymentId(),
            item.getAmount(), item.getLotId());
        // 제작 불가 건: 작업은 첫 실행 때 이미 REFUNDING → 이번에 성공하면 finishItem이 REFUNDED로
        Long refundingJobId = isImpossibleRefund(request) ? request.getJobId() : null;
        return new ExecutionPlan(refundId, botId, request.getRequesterId(), request.getKind(), refundingJobId,
            List.of(plan));
    }

    // 이번에는 실행하지 않음. 작업 상태를 이미 바꿨으면 예외로 트랜잭션 전체를 되돌림 (Facade가 잡아 다음 주기에 다시)
    private static Optional<ExecutionPlan> skip(long refundId, Long refundingJobId) {
        if (refundingJobId != null) {
            throw new ExecutionSkipped(refundId);
        }
        return Optional.empty();
    }

    private static boolean isImpossibleRefund(RefundRequest request) {
        return request.getKind() == RefundKind.INITIAL && request.isAutoCreated();
    }

    // 신청 항목은 결제 1건 (정산 항목은 실행 시작 때 추가됨)
    private long singleAppliedPaymentId(long refundId) {
        List<Long> paymentIds = itemRepository.findPaymentIdsByRefundId(refundId);
        if (paymentIds.size() != 1) {
            throw new IllegalStateException("신청 항목은 결제 1건: refund " + refundId);
        }
        return paymentIds.getFirst();
    }

    // 정산 대상 충전 결제 ID: 묶음의 결제 ID는 바뀌지 않는 값 → 잠금 없이 읽음
    // 읽은 뒤 생긴 충전은 settlePaidTokens가 걸러서 다음 주기에 다시
    private List<Long> paidLotPaymentIds(long botId) {
        return tokenWalletQueryService.findLotSummaries(List.of(botId)).stream()
            .filter(lot -> lot.kind() == TokenLotKind.PAID && lot.paymentId() != null)
            .map(LotSummary::paymentId)
            .toList();
    }

    // 최초 환불 정산 금액 (BR-REF-02): 충전 건마다 내림(실결제액 × 남은 수량 ÷ 처음 수량), 미환불액이 상한
    // 비어 있음 = 아직 정산할 수 없음 (예약 중인 토큰, 진행 중인 일반 환불, 방금 생긴 충전)
    // payments: start()가 요청 행보다 먼저 ID 순으로 잠근 결제 (payment → refund_request → wallet → lot)
    private Optional<List<Settlement>> settlePaidTokens(long botId, Map<Long, RefundablePayment> payments) {
        List<Settlement> settlements = new ArrayList<>();
        for (PaidLot lot : tokenLotRefundService.findPaidLots(botId)) { // 지갑 → 묶음 잠금 읽기 (최신 값)
            if (lot.reserved() > 0) {
                return Optional.empty(); // 질문 처리 중인 토큰: 확정·반환된 뒤 남은 수량으로 정산
            }
            if (lot.available() == 0) {
                continue;
            }
            if (lot.refundLocked() || !payments.containsKey(lot.paymentId())) {
                return Optional.empty(); // 진행 중인 일반 환불, 잠금 없이 읽은 뒤 생긴 충전 → 정리된 뒤 다시
            }
            RefundablePayment payment = payments.get(lot.paymentId());
            long amount = PaidTokenSettlement.amount(payment.amount(), lot.available(), lot.initialQty(),
                payment.refundableAmount());
            if (amount > 0) {
                settlements.add(new Settlement(lot, payment, amount));
            }
        }
        // TODO(#75): 미확정 충전 주문(결제 대기) 정리 후 정산. 지금은 최초 환불 접수 후 새 주문만 막혀 있음
        return Optional.of(settlements);
    }

    // TX B: 항목 하나의 PG 결과 반영. 성공이면 결제 환불액(계약 C)과 묶음 회수까지 같이
    @Transactional
    public void finishItem(ExecutionPlan plan, ItemPlan item, RefundExecutionStatus result, String errorCode) {
        chatbotService.lockBot(plan.botId());
        if (result == RefundExecutionStatus.SUCCEEDED && plan.refundingJobId() != null && item.lotId() == null) {
            // 제작비 환불 성공 → 작업 REFUNDED (계약 B, 요청·결제 행 잠금 전에)
            productionJobRefundService.completeRefund(plan.botId(), plan.refundingJobId(), item.paymentId());
        }
        if (result == RefundExecutionStatus.SUCCEEDED) {
            // 성공이면 결제 환불액을 바꾸므로 결제 행을 요청 행보다 먼저 잠금 (계약 A, payment → refund_request)
            paymentRefundSupport.findRefundablePayment(item.paymentId())
                .orElseThrow(() -> new IllegalStateException("환불할 결제가 없음: " + item.paymentId()));
        }
        lockSupport.lock(plan.refundId()); // 같은 요청을 다루는 다른 트랜잭션과 한 줄로
        RefundItem row = itemRepository.findById(item.itemId()).orElseThrow();
        RefundAttempt attempt = attemptRepository.findById(item.attemptId()).orElseThrow();

        Instant now = clock.instant();
        attempt.finish(result, errorCode, now);
        row.finish(result, now);
        if (result == RefundExecutionStatus.SUCCEEDED) {
            paymentRefundSupport.applyRefund(item.paymentId(), item.amount());
            if (item.lotId() != null) {
                // 돈은 이미 나갔으므로 수량이 달라도 예외 없이 남은 만큼 회수 (던지면 결과 기록이 롤백됨)
                tokenLotRefundService.recoverLot(plan.botId(), item.lotId());
            }
        }
    }

    // 대조 대상 조회 (#69, API-07-07): 불명 항목 또는 staleBefore 전부터 멈춘 진행 중 항목. 아니면 비어 있음
    // 결제 행만 잠깐 잠가 PG 결제 ID·환불액을 읽음 (다른 행을 쥐지 않아 교착 없음)
    // 판단은 Facade가, 반영은 resolveItem이 잠근 뒤 다시 확인
    @Transactional
    public Optional<ReconcileTarget> findReconcileTarget(long itemId, Instant staleBefore) {
        RefundItem item = itemRepository.findById(itemId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        boolean target = item.getStatus() == RefundExecutionStatus.UNKNOWN
            || (item.getStatus() == RefundExecutionStatus.PROCESSING && item.getUpdatedAt().isBefore(staleBefore));
        if (!target) {
            return Optional.empty();
        }
        RefundRequest request = requestRepository.findById(item.getRefundId()).orElseThrow();
        RefundAttempt attempt = attemptRepository.findFirstByItemIdOrderByAttemptDesc(itemId).orElseThrow();
        RefundablePayment payment = paymentRefundSupport.findRefundablePayment(item.getPaymentId())
            .orElseThrow(() -> new IllegalStateException("환불할 결제가 없음: " + item.getPaymentId()));

        Long refundingJobId = isImpossibleRefund(request) ? request.getJobId() : null;
        ItemPlan plan = new ItemPlan(item.getId(), attempt.getId(), item.getPaymentId(), payment.pgPaymentId(),
            item.getAmount(), item.getLotId());
        return Optional.of(new ReconcileTarget(
            new ExecutionPlan(request.getId(), request.getBotId(), request.getRequesterId(), request.getKind(),
                refundingJobId, List.of(plan)),
            payment.refundedAmount(), attempt.getCreatedAt()));
    }

    // 대조 결과 반영 (#69): 불명·멈춘 항목을 PG 조회 결과로 확정
    // 잠금 순서는 TX B와 같음: bot → production_job → payment → refund_request → item
    // 판단에 쓴 값(항목 상태, 우리 쪽 결제 환불액)이 잠근 뒤 달라졌으면 ReconcileSkipped로 전체를 되돌림
    @Transactional
    public void resolveItem(ReconcileTarget target, RefundExecutionStatus result) {
        if (result != RefundExecutionStatus.SUCCEEDED && result != RefundExecutionStatus.FAILED) {
            throw new IllegalArgumentException("대조 결과가 아닌 상태: " + result);
        }
        ExecutionPlan plan = target.plan();
        ItemPlan item = plan.items().getFirst();

        chatbotService.lockBot(plan.botId());
        if (result == RefundExecutionStatus.SUCCEEDED && plan.refundingJobId() != null && item.lotId() == null) {
            productionJobRefundService.completeRefund(plan.botId(), plan.refundingJobId(), item.paymentId());
        }
        RefundablePayment payment = paymentRefundSupport.findRefundablePayment(item.paymentId())
            .orElseThrow(() -> new IllegalStateException("환불할 결제가 없음: " + item.paymentId()));
        lockSupport.lock(plan.refundId());
        RefundItem row = itemRepository.findByIdForUpdate(item.itemId()).orElseThrow();
        if (!row.isResolvable() || payment.refundedAmount() != target.refundedAmount()) {
            throw new ReconcileSkipped(item.itemId()); // 다른 대조가 먼저 확정했거나 결제가 바뀜
        }

        Instant now = clock.instant();
        RefundAttempt attempt = attemptRepository.findById(item.attemptId()).orElseThrow();
        attempt.resolve(result, result == RefundExecutionStatus.FAILED ? "PG_NOT_CANCELLED" : null, now);
        row.resolve(result, now);
        if (result == RefundExecutionStatus.SUCCEEDED) {
            paymentRefundSupport.applyRefund(item.paymentId(), item.amount());
            if (item.lotId() != null) {
                tokenLotRefundService.recoverLot(plan.botId(), item.lotId());
            }
        }
    }

    // TX C: 항목 결과를 모아 요청 결과를 정하고 후속 처리
    // 이미 결과가 정해졌으면 아무것도 하지 않음 (결과 계산이 빠진 요청 정리가 먼저 끝낸 경우)
    @Transactional
    public void complete(ExecutionPlan plan) {
        chatbotService.lockBot(plan.botId());
        RefundRequest request = lockSupport.lock(plan.refundId());
        if (!request.isAwaitingResult()) {
            return;
        }
        finishRequest(plan, request);
    }

    // 결과 계산이 빠진 요청 정리 (#69 리뷰): 항목 확정(TX B·대조)은 커밋됐는데 TX C가 실패해 멈춘 요청
    // 잠근 뒤 다시 확인: 진행 중·불명, staleBefore 전부터 그대로(막 시작한 재시도 제외), 항목이 모두 확정. 정리했으면 true
    @Transactional
    public boolean completeAwaiting(long refundId, Instant staleBefore) {
        RefundRequest snapshot = requestRepository.findById(refundId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        ExecutionPlan plan = new ExecutionPlan(refundId, snapshot.getBotId(), snapshot.getRequesterId(),
            snapshot.getKind(), isImpossibleRefund(snapshot) ? snapshot.getJobId() : null, List.of());

        chatbotService.lockBot(plan.botId());
        RefundRequest request = lockSupport.lock(refundId); // refresh로 최신 상태·수정 시각
        boolean awaiting = request.isAwaitingResult() && request.getUpdatedAt().isBefore(staleBefore)
            && itemRepository.findByRefundIdOrderByIdAsc(refundId).stream().allMatch(item ->
            item.getStatus() == RefundExecutionStatus.SUCCEEDED
                || item.getStatus() == RefundExecutionStatus.FAILED);
        if (!awaiting) {
            return false;
        }
        finishRequest(plan, request);
        return true;
    }

    // 요청 결과 계산과 후속 처리 (알림은 recordOnce라 다시 실행해도 한 번만)
    private void finishRequest(ExecutionPlan plan, RefundRequest request) {
        RefundStatus result = resultOf(itemRepository.findByRefundIdOrderByIdAsc(plan.refundId()));
        request.finishExecution(result, clock.instant());

        boolean generalToken = plan.kind() == RefundKind.GENERAL_TOKEN;
        switch (result) {
            case COMPLETED -> {
                switch (plan.kind()) {
                    case GENERAL_TOKEN -> notifyCustomer(plan, "REFUND_COMPLETED", "토큰 환불이 완료되었습니다.");
                    case LATE_PAYMENT -> notifyCustomer(plan, "REFUND_COMPLETED",
                        "유효시간이 지난 뒤 승인된 결제를 전액 환불했습니다.");
                    default -> {
                        chatbotService.revoke(plan.botId()); // 최초 환불 완료 → 챗봇 종료 (제작 불가 건은 승인 전 챗봇)
                        tokenLotRefundService.recoverBasic(plan.botId()); // 남은 기본 토큰 회수 (AC-47c, 원장 RECOVER)
                        notifyCustomer(plan, "REFUND_COMPLETED", plan.refundingJobId() != null
                            ? "제작을 진행할 수 없어 결제하신 제작비를 환불했습니다."
                            : "환불이 완료되었습니다. 챗봇 서비스는 종료되었습니다.");
                    }
                }
            }
            case FAILED -> {
                if (generalToken) {
                    // 확정 실패: 기존 요청은 종료하고 잠금 해제, 재시도 없이 새 신청 (BR-REF-04)
                    generalTokenLots.unlock(request);
                    notifyCustomer(plan, "REFUND_FAILED",
                        "토큰 환불 처리에 실패했습니다. 토큰은 다시 사용할 수 있으며, 필요하면 새로 신청해 주세요.");
                } else {
                    notifyCustomer(plan, "REFUND_FAILED", "환불 처리에 실패했습니다. 운영자가 확인한 뒤 안내드립니다.");
                }
            }
            case PARTIAL -> // 최초 환불에서만 생김 (항목이 여러 개). 차단 유지, 실패 항목은 운영자 재시도(API-07-08)
                notifyCustomer(plan, "REFUND_PARTIAL", "환불 일부가 처리되지 않았습니다. 운영자가 확인한 뒤 안내드립니다.");
            default -> {
                // UNKNOWN: 돈이 나갔는지 모르는 항목이 있음 → 차단·묶음 잠금 유지, 대조(API-07-07·5분 자동)로 확정
            }
        }
    }

    // 항목 결과 → 요청 결과: 하나라도 불명(또는 결과 없음)이면 UNKNOWN, 전부 성공 COMPLETED, 섞이면 PARTIAL, 전부 실패 FAILED
    static RefundStatus resultOf(List<RefundItem> items) {
        boolean anyUnsettled = items.stream().anyMatch(item ->
            item.getStatus() != RefundExecutionStatus.SUCCEEDED && item.getStatus() != RefundExecutionStatus.FAILED);
        if (anyUnsettled) {
            return RefundStatus.UNKNOWN;
        }
        long succeeded = items.stream().filter(item -> item.getStatus() == RefundExecutionStatus.SUCCEEDED).count();
        if (succeeded == items.size()) {
            return RefundStatus.COMPLETED;
        }
        return succeeded > 0 ? RefundStatus.PARTIAL : RefundStatus.FAILED;
    }

    // 고객 신청이면 신청자, 시스템 자동 등록이면 워크스페이스 주인에게 (#69)
    private void notifyCustomer(ExecutionPlan plan, String event, String message) {
        Long recipientId = plan.requesterId() != null
            ? plan.requesterId()
            : accountService.requireWorkspaceOwnerId(chatbotService.findWorkspaceId(plan.botId()));
        notificationService.recordOnce(recipientId, event + ":refund:" + plan.refundId(),
            NotificationType.REFUND_RESULT,
            new NotificationTarget(NotificationTargetType.REFUND_REQUEST, plan.refundId()), message);
    }

    private record Settlement(PaidLot lot, RefundablePayment payment, long amount) {
    }

    // TX A가 정한 실행 대상. PG 호출과 TX B·C에 그대로 넘김. items는 신청 항목이 먼저
    // refundingJobId: 제작 불가 최초 환불이면 계약 B로 함께 바꾸는 작업 ID, 아니면 null
    public record ExecutionPlan(long refundId, long botId, Long requesterId, RefundKind kind, Long refundingJobId,
                                List<ItemPlan> items) {
    }

    // TX A를 되돌리고 이번 실행을 건너뜀. 실패가 아니라 "아직 실행할 때가 아님" (Facade가 잡음)
    static final class ExecutionSkipped extends RuntimeException {
        ExecutionSkipped(long refundId) {
            super("환불 실행을 다음 주기로 미룸: refund " + refundId, null, false, false);
        }
    }

    // 대조 대상: 실행 계획(항목 1건) + 판단에 쓸 우리 쪽 결제 환불액·마지막 시도 시작 시각
    public record ReconcileTarget(ExecutionPlan plan, long refundedAmount, Instant attemptStartedAt) {
    }

    // 대조 반영을 되돌리고 건너뜀: 판단 뒤 상태가 바뀜 (Facade가 잡음)
    static final class ReconcileSkipped extends RuntimeException {
        ReconcileSkipped(long itemId) {
            super("환불 대조를 건너뜀: refund item " + itemId, null, false, false);
        }
    }

    // 항목 하나의 PG 호출 정보. lotId는 토큰 묶음 항목(일반 토큰·정산)일 때만
    public record ItemPlan(long itemId, long attemptId, long paymentId, String pgPaymentId, long amount,
                           Long lotId) {
    }
}
