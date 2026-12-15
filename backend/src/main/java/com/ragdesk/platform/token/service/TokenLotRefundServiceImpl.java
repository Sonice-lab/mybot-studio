package com.ragdesk.platform.token.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import com.ragdesk.platform.token.entity.TokenLot;
import com.ragdesk.platform.token.entity.TokenLotKind;
import com.ragdesk.platform.token.entity.TokenWallet;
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
    private final Clock clock;

    TokenLotRefundServiceImpl(TokenWalletRepository walletRepository, TokenLotRepository lotRepository, Clock clock) {
        this.walletRepository = walletRepository;
        this.lotRepository = lotRepository;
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

    // 잠금 순서: 지갑 → 묶음. 다른 챗봇의 묶음을 잘못 잠그지 않도록 지갑이 같은지 확인
    private TokenLot requireLotOfBot(long botId, long lotId) {
        TokenWallet wallet = walletRepository.findByBotIdForUpdate(botId)
            .orElseThrow(() -> new IllegalArgumentException("지갑이 없습니다: bot " + botId));
        TokenLot lot = lotRepository.findByIdForUpdate(lotId)
            .orElseThrow(() -> new IllegalArgumentException("묶음이 없습니다: lot " + lotId));
        if (!lot.getWalletId().equals(wallet.getId())) {
            throw new IllegalArgumentException("이 챗봇의 묶음이 아닙니다: bot " + botId + ", lot " + lotId);
        }
        return lot;
    }

}
