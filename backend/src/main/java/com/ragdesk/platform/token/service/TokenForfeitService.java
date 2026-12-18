package com.ragdesk.platform.token.service;

import com.ragdesk.platform.token.entity.TokenLedger;
import com.ragdesk.platform.token.entity.TokenLot;
import com.ragdesk.platform.token.entity.TokenWallet;
import com.ragdesk.platform.token.repository.TokenLedgerRepository;
import com.ragdesk.platform.token.repository.TokenLotRepository;
import com.ragdesk.platform.token.repository.TokenWalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// 탈퇴 시 잔여 토큰 포기 (#70, BR-ACC-02). 탈퇴 완료(API-02-09)에서 호출
// - 호출자 트랜잭션 안에서만 (MANDATORY): 회원 WITHDRAWN 전환·챗봇 비활성과 함께 커밋·롤백
// - 잠금 순서: 호출자가 챗봇을 먼저 잠금 → 여기서 지갑 → 묶음
// - 환불 잠금 묶음은 건드리지 않음 (호출자가 진행 중 환불이 없음을 확인한 뒤 부르므로 보통 없음)
// - 예약 중인 수량은 그대로: 질문이 끝나면 확정·반환됨
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class TokenForfeitService {

    private final TokenWalletRepository walletRepository;
    private final TokenLotRepository lotRepository;
    private final TokenLedgerRepository ledgerRepository;
    private final Clock clock;

    public TokenForfeitService(TokenWalletRepository walletRepository, TokenLotRepository lotRepository,
                               TokenLedgerRepository ledgerRepository, Clock clock) {
        this.walletRepository = walletRepository;
        this.lotRepository = lotRepository;
        this.ledgerRepository = ledgerRepository;
        this.clock = clock;
    }

    // 챗봇의 남은 가용 토큰을 모두 포기하고 포기한 수량을 돌려줌. 지갑이 없거나 남은 게 없으면 0 → 두 번 불러도 안전
    public int forfeitAll(long botId) {
        Optional<TokenWallet> wallet = walletRepository.findByBotIdForUpdate(botId);
        if (wallet.isEmpty()) {
            return 0;
        }
        Instant now = Instant.now(clock);
        int total = 0;
        for (TokenLot lot : lotRepository.findAllForUpdate(wallet.get().getId())) {
            if (lot.isRefundLocked()) {
                continue;
            }
            int quantity = lot.recoverAvailable(now);
            if (quantity == 0) {
                continue;
            }
            wallet.get().recover(quantity, now);
            // 누적 소멸량을 키에 넣음: 같은 포기의 이중 기록은 막고, 나중에 반환된 예약분을 또 포기하면 다른 키
            String eventKey = "FORFEIT:lot:" + lot.getId() + ":" + lot.getRecovered();
            ledgerRepository.save(TokenLedger.forfeit(wallet.get().getId(), lot.getId(), quantity, eventKey, now));
            total += quantity;
        }
        return total;
    }
}
