package com.ragdesk.platform.token.service;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.token.dto.LedgerView;
import com.ragdesk.platform.token.dto.WalletView;
import com.ragdesk.platform.token.entity.TokenLedger;
import com.ragdesk.platform.token.entity.TokenLotKind;
import com.ragdesk.platform.token.entity.TokenWallet;
import com.ragdesk.platform.token.repository.LotBalance;
import com.ragdesk.platform.token.repository.TokenLedgerRepository;
import com.ragdesk.platform.token.repository.TokenLotRepository;
import com.ragdesk.platform.token.repository.TokenWalletRepository;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ragdesk.platform.token.service.TokenLotRefundService.PaidLot;
import com.ragdesk.platform.token.entity.TokenLot;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

// 지갑·원장 조회 (API-06-09·06-10, #29). 소유권 확인은 컨트롤러에서 먼저 끝낼 것
// readOnly 트랜잭션 → 지갑과 묶음을 따로 읽어도 같은 시점의 값 (MySQL 일관된 읽기)
@Service
public class TokenWalletQueryService {

    static final int PAGE_SIZE = 30; // 06-10은 limit 요청 값 없음 → 고정

    private final TokenWalletRepository walletRepository;
    private final TokenLotRepository lotRepository;
    private final TokenLedgerRepository ledgerRepository;

    public TokenWalletQueryService(TokenWalletRepository walletRepository, TokenLotRepository lotRepository,
                                   TokenLedgerRepository ledgerRepository) {
        this.walletRepository = walletRepository;
        this.lotRepository = lotRepository;
        this.ledgerRepository = ledgerRepository;
    }

    // 지갑이 없으면(최초 승인 전) 모두 0
    @Transactional(readOnly = true)
    public WalletView getWallet(long botId) {
        return walletRepository.findByBotId(botId).map(this::toView).orElse(WalletView.EMPTY);
    }

    // 방문자 질문의 부족 우선 검사 (#68). 잠그지 않음 → 실제 판단은 예약 트랜잭션에서 다시 함
    @Transactional(readOnly = true)
    public boolean hasUsable(long botId) {
        return getWallet(botId).available() > 0;
    }

    // 최신순 30건. cursor 형식 오류 → VALIDATION_FAILED (400)
    @Transactional(readOnly = true)
    public CursorPage<LedgerView> getLedger(long botId, String cursor) {
        Long cursorId = cursor == null ? null : decode(cursor); // 지갑 유무와 상관없이 잘못된 커서는 400
        Optional<TokenWallet> wallet = walletRepository.findByBotId(botId);
        if (wallet.isEmpty()) {
            return new CursorPage<>(List.of(), null);
        }

        // 1건 더 읽어서 다음 페이지가 있는지 판단
        List<TokenLedger> rows = ledgerRepository.findPage(wallet.get().getId(), cursorId, Limit.of(PAGE_SIZE + 1));
        boolean hasMore = rows.size() > PAGE_SIZE;
        List<TokenLedger> page = rows.subList(0, Math.min(rows.size(), PAGE_SIZE));

        String nextCursor = hasMore ? encode(page.getLast().getId()) : null;
        return new CursorPage<>(page.stream().map(LedgerView::from).toList(), nextCursor);
    }

    private WalletView toView(TokenWallet wallet) {
        long locked = 0;
        long basic = 0;
        long paid = 0;
        for (LotBalance balance : lotRepository.sumAvailableByKind(wallet.getId())) {
            long available = balance.available() == null ? 0 : balance.available();
            if (Boolean.TRUE.equals(balance.refundLocked())) {
                locked += available;            // 환불 신청 중 → 쓸 수 없음
            } else if (balance.kind() == TokenLotKind.BASIC) {
                basic += available;
            } else {
                paid += available;
            }
        }
        return new WalletView(wallet.getAvailable() - locked, wallet.getReserved(), locked, basic, paid);
    }

    // cursor: 마지막 항목 id를 Base64url로 감싼 불투명 문자열
    private static String encode(long id) {
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(Long.toString(id).getBytes(StandardCharsets.UTF_8));
    }

    private static long decode(String cursor) {
        try {
            long id = Long.parseLong(new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8));
            if (id < 1) {
                throw new IllegalArgumentException("invalid ledger cursor");
            }
            return id;
        } catch (IllegalArgumentException e) { // NumberFormatException도 여기 포함
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
    }

    // #39 결제 목록의 일반 토큰 환불 자격 표시용 (#69). 결제 ID → 유료 묶음, 잠그지 않음. 지급 전 결제는 결과에 없음
    @Transactional(readOnly = true)
    public Map<Long, PaidLot> findPaidLotsByPaymentIds(Collection<Long> paymentIds) {
        if (paymentIds.isEmpty()) {
            return Map.of();
        }
        return lotRepository.findByPaymentIdIn(paymentIds).stream()
            .collect(Collectors.toMap(TokenLot::getPaymentId, PaidLot::from));
    }

    // #70 탈퇴 조건 확인용: 챗봇들의 묶음 요약. 잠그지 않음, 지갑이 없는 챗봇은 결과에 없음
    @Transactional(readOnly = true)
    public List<LotSummary> findLotSummaries(Collection<Long> botIds) {
        if (botIds.isEmpty()) {
            return List.of();
        }
        return lotRepository.findSummariesByBotIds(botIds);
    }
}
