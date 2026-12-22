package com.ragdesk.platform.token.service;

import java.time.Clock;
import java.time.Instant;

import com.ragdesk.platform.token.entity.TokenLedger;
import com.ragdesk.platform.token.entity.TokenLedgerKind;
import com.ragdesk.platform.token.entity.TokenLot;
import com.ragdesk.platform.token.entity.TokenWallet;
import com.ragdesk.platform.token.repository.TokenLedgerRepository;
import com.ragdesk.platform.token.repository.TokenLotRepository;
import com.ragdesk.platform.token.repository.TokenWalletRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// TokenGrantService 구현 (#28). 호출 조건은 인터페이스 주석 참고
// MANDATORY: 부르는 쪽 트랜잭션이 없으면 IllegalTransactionStateException (승인·결제 확정과 함께 커밋되도록)
@Service
@Transactional(propagation = Propagation.MANDATORY)
class TokenGrantServiceImpl implements TokenGrantService {

    // 최초 승인 기본 지급 수량 (BR-TOK, 상세설계 10장)
    static final int BASIC_QUANTITY = 100;

    private final TokenWalletRepository walletRepository;
    private final TokenLotRepository lotRepository;
    private final TokenLedgerRepository ledgerRepository;
    private final Clock clock;
    private final LowBalanceNotifier lowBalanceNotifier;

    TokenGrantServiceImpl(TokenWalletRepository walletRepository, TokenLotRepository lotRepository,
                          TokenLedgerRepository ledgerRepository, Clock clock, LowBalanceNotifier lowBalanceNotifier) {
        this.walletRepository = walletRepository;
        this.lotRepository = lotRepository;
        this.ledgerRepository = ledgerRepository;
        this.clock = clock;
        this.lowBalanceNotifier = lowBalanceNotifier;
    }

    @Override
    public void grantBasic(long botId) {
        String grantKey = basicGrantKey(botId);
        if (lotRepository.existsByGrantKey(grantKey)) {
            return; // 이미 지급됨 (재승인 등)
        }
        Instant now = Instant.now(clock);
        TokenWallet wallet = lockOrOpenWallet(botId, now);
        TokenLot lot = lotRepository.save(TokenLot.basic(wallet.getId(), BASIC_QUANTITY, grantKey, now));
        deposit(wallet, lot, TokenLedgerKind.BASIC_GRANT, BASIC_QUANTITY, grantKey, now);
    }

    @Override
    public void grantPurchased(long botId, long paymentId, int quantity) {
        if (quantity < 1) {
            throw new IllegalArgumentException("충전 수량은 1 이상이어야 합니다: " + quantity);
        }
        String grantKey = purchasedGrantKey(paymentId);
        if (lotRepository.existsByGrantKey(grantKey)) {
            return; // 같은 결제로 이미 지급됨 (결제 확정 재처리 등)
        }
        Instant now = Instant.now(clock);
        TokenWallet wallet = lockOrOpenWallet(botId, now);
        TokenLot lot = lotRepository.save(TokenLot.purchased(wallet.getId(), paymentId, quantity, grantKey, now));
        deposit(wallet, lot, TokenLedgerKind.PURCHASE_GRANT, quantity, grantKey, now);
        lowBalanceNotifier.afterCharge(wallet); // 충전으로 기준을 넘으면 부족 알림 다시 가능 (#71)
    }

    // 지갑은 첫 지급 때 만듦. 챗봇 행이 이미 잠겨 있어 같은 챗봇의 지갑이 동시에 두 개 생기지 않음
    private TokenWallet lockOrOpenWallet(long botId, Instant now) {
        return walletRepository.findByBotIdForUpdate(botId)
            .orElseGet(() -> walletRepository.save(TokenWallet.open(botId, now)));
    }

    // 지갑 잔액 증가 + 원장 기록을 한 곳에서 (둘 중 하나만 되는 일이 없도록)
    private void deposit(TokenWallet wallet, TokenLot lot, TokenLedgerKind kind, int quantity, String grantKey,
                         Instant now) {
        wallet.deposit(quantity, now);
        // 지급 원장의 event_key = grant_key (지급 1건당 원장 1행, UK event_key로 이중 기록 방지)
        ledgerRepository.save(TokenLedger.grant(wallet.getId(), lot.getId(), kind, quantity, grantKey, now));
    }

    // grant_key: 기본은 챗봇 ID 기반, 충전은 결제 ID 기반 고정값 (ERD 7.3)
    static String basicGrantKey(long botId) {
        return "BASIC:bot:" + botId;
    }

    static String purchasedGrantKey(long paymentId) {
        return "PAID:payment:" + paymentId;
    }
}
