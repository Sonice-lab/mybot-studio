package com.ragdesk.platform.token.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.ragdesk.platform.token.entity.TokenLedger;
import com.ragdesk.platform.token.entity.TokenLot;
import com.ragdesk.platform.token.entity.TokenLotKind;
import com.ragdesk.platform.token.entity.TokenWallet;
import com.ragdesk.platform.token.repository.TokenLedgerRepository;
import com.ragdesk.platform.token.repository.TokenLotRepository;
import com.ragdesk.platform.token.repository.TokenWalletRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// TokenLotRefundService 구현 (#67). 호출 조건은 인터페이스 주석 참고
@Service
@Transactional(propagation = Propagation.MANDATORY)
class TokenLotRefundServiceImpl implements TokenLotRefundService {

    private final TokenWalletRepository walletRepository;
    private final TokenLotRepository lotRepository;
    private final TokenLedgerRepository ledgerRepository;
    private final Clock clock;

    TokenLotRefundServiceImpl(TokenWalletRepository walletRepository, TokenLotRepository lotRepository,
                              TokenLedgerRepository ledgerRepository, Clock clock) {
        this.walletRepository = walletRepository;
        this.lotRepository = lotRepository;
        this.ledgerRepository = ledgerRepository;
        this.clock = clock;
    }

    @Override
    public List<PaidLot> findPaidLots(long botId) {
        return walletRepository.findByBotIdForUpdate(botId)
            .map(wallet -> lotRepository.findByKindForUpdate(wallet.getId(), TokenLotKind.PAID).stream()
                .map(PaidLot::from)
                .toList())
            .orElse(List.of());
    }

    @Override
    public void lockLot(long botId, long lotId) {
        requireLotOfBot(botId, lotId).lockForRefund(Instant.now(clock));
    }

    @Override
    public void unlockLot(long botId, long lotId) {
        requireLotOfBot(botId, lotId).unlockForRefund(Instant.now(clock));
    }

    @Override
    public int recoverBasic(long botId) {
        Optional<TokenWallet> wallet = walletRepository.findByBotIdForUpdate(botId);
        if (wallet.isEmpty()) {
            return 0;
        }
        Instant now = Instant.now(clock);
        int total = 0;
        for (TokenLot lot : lotRepository.findByKindForUpdate(wallet.get().getId(), TokenLotKind.BASIC)) {
            total += recover(wallet.get(), lot, now);
        }
        return total;
    }

    @Override
    public int recoverLot(long botId, long lotId) {
        TokenWallet wallet = walletRepository.findByBotIdForUpdate(botId)
            .orElseThrow(() -> new IllegalArgumentException("지갑이 없습니다: bot " + botId));
        TokenLot lot = requireLotOfWallet(wallet, lotId);
        return recover(wallet, lot, Instant.now(clock));
    }

    // 묶음의 남은 가용을 회수하고 지갑·원장에 반영
    private int recover(TokenWallet wallet, TokenLot lot, Instant now) {
        int quantity = lot.recoverAvailable(now);
        if (quantity == 0) {
            return 0;
        }
        wallet.recover(quantity, now);
        // 회수 누적값을 키에 넣음: 같은 회수의 이중 기록은 막고, 나중에 반환분을 또 회수하는 경우는 다른 키
        String eventKey = "RECOVER:lot:" + lot.getId() + ":" + lot.getRecovered();
        ledgerRepository.save(TokenLedger.recover(wallet.getId(), lot.getId(), quantity, eventKey, now));
        return quantity;
    }

    // 잠금 순서: 지갑 → 묶음. 다른 챗봇의 묶음을 잘못 잠그지 않도록 지갑이 같은지 확인
    private TokenLot requireLotOfBot(long botId, long lotId) {
        TokenWallet wallet = walletRepository.findByBotIdForUpdate(botId)
            .orElseThrow(() -> new IllegalArgumentException("지갑이 없습니다: bot " + botId));
        return requireLotOfWallet(wallet, lotId);
    }

    private TokenLot requireLotOfWallet(TokenWallet wallet, long lotId) {
        TokenLot lot = lotRepository.findByIdForUpdate(lotId)
            .orElseThrow(() -> new IllegalArgumentException("묶음이 없습니다: lot " + lotId));
        if (!lot.getWalletId().equals(wallet.getId())) {
            throw new IllegalArgumentException("이 지갑의 묶음이 아닙니다: wallet " + wallet.getId() + ", lot " + lotId);
        }
        return lot;
    }

}
