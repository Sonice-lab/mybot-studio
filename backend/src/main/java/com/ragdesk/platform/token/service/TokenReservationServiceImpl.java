package com.ragdesk.platform.token.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import com.ragdesk.platform.token.entity.TokenLedger;
import com.ragdesk.platform.token.entity.TokenLedgerKind;
import com.ragdesk.platform.token.entity.TokenLot;
import com.ragdesk.platform.token.entity.TokenReservation;
import com.ragdesk.platform.token.entity.TokenWallet;
import com.ragdesk.platform.token.repository.TokenLedgerRepository;
import com.ragdesk.platform.token.repository.TokenLotRepository;
import com.ragdesk.platform.token.repository.TokenReservationRepository;
import com.ragdesk.platform.token.repository.TokenWalletRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// TokenReservationService 구현 (#29). 호출 조건은 인터페이스 주석 참고
// MANDATORY: 부르는 쪽 트랜잭션이 없으면 IllegalTransactionStateException (질문 결과 기록과 함께 커밋되도록)
// 잠금 순서: 챗봇(호출자 lockBot) → 지갑 → 묶음
@Service
@Transactional(propagation = Propagation.MANDATORY)
class TokenReservationServiceImpl implements TokenReservationService {

    // 예약 만료 (ERD 7.3: 예약 90초)
    static final Duration RESERVATION_TTL = Duration.ofSeconds(90);
    // token_reservations.request_key 컬럼 길이
    static final int REQUEST_KEY_MAX_LENGTH = 64;

    private final TokenWalletRepository walletRepository;
    private final TokenLotRepository lotRepository;
    private final TokenReservationRepository reservationRepository;
    private final TokenLedgerRepository ledgerRepository;
    private final Clock clock;
    private final LowBalanceNotifier lowBalanceNotifier;

    private final EntityManager entityManager;

    TokenReservationServiceImpl(TokenWalletRepository walletRepository, TokenLotRepository lotRepository,
                                TokenReservationRepository reservationRepository,
                                TokenLedgerRepository ledgerRepository, EntityManager entityManager, Clock clock,
                                LowBalanceNotifier lowBalanceNotifier) {
        this.walletRepository = walletRepository;
        this.lotRepository = lotRepository;
        this.reservationRepository = reservationRepository;
        this.ledgerRepository = ledgerRepository;
        this.entityManager = entityManager;
        this.clock = clock;
        this.lowBalanceNotifier = lowBalanceNotifier;
    }

    @Override
    public ReserveResult reserve(long botId, String requestKey, long knowledgeVersionId, long settingId) {
        if (requestKey == null || requestKey.isBlank() || requestKey.length() > REQUEST_KEY_MAX_LENGTH) {
            throw new IllegalArgumentException("요청 키는 1~" + REQUEST_KEY_MAX_LENGTH + "자여야 합니다");
        }

        // 같은 질문이 다시 오면 새로 차감하지 않음 (챗봇 잠금 아래라 확인과 저장 사이에 끼어드는 요청 없음)
        Optional<TokenReservation> existing = reservationRepository.findByBotIdAndRequestKey(botId, requestKey);
        if (existing.isPresent()) {
            return new ReserveResult.Duplicate(existing.get().isReserved());
        }

        Optional<TokenWallet> wallet = walletRepository.findByBotIdForUpdate(botId);
        if (wallet.isEmpty() || wallet.get().getAvailable() < 1) {
            return new ReserveResult.Insufficient();
        }
        // 환불 잠금 묶음은 지갑 가용에는 포함되지만 쓸 수 없음 → 쓸 묶음이 없으면 부족
        Optional<TokenLot> lot = lotRepository.findFirstUsableForUpdate(wallet.get().getId());
        if (lot.isEmpty()) {
            return new ReserveResult.Insufficient();
        }

        Instant now = Instant.now(clock);
        wallet.get().reserveOne(now);
        lot.get().reserveOne(now);
        TokenReservation reservation = reservationRepository.save(TokenReservation.reserve(
            lot.get().getId(), botId, requestKey, knowledgeVersionId, settingId, now, RESERVATION_TTL));
        ledgerRepository.save(TokenLedger.forReservation(
            wallet.get().getId(), lot.get().getId(), reservation.getId(), TokenLedgerKind.RESERVE, now));

        return new ReserveResult.Reserved(reservation.getId(), reservation.getExpiresAt());
    }

    @Override
    public boolean settle(long reservationId, Settlement settlement) {
        // ① 어느 지갑·묶음인지 알기 위해 먼저 읽음 (잠금 없이)
        TokenReservation reservation = reservationRepository.findById(reservationId)
            .orElseThrow(() -> new IllegalArgumentException("예약이 없습니다: " + reservationId));

        // ②~③ 설계서 잠금 순서대로: 지갑 → 묶음 (챗봇은 호출자가 이미 잠금)
        TokenWallet wallet = walletRepository.findByBotIdForUpdate(reservation.getBotId())
            .orElseThrow(() -> new IllegalStateException("예약의 지갑이 없습니다: " + reservationId));
        TokenLot lot = lotRepository.findByIdForUpdate(reservation.getLotId())
            .orElseThrow(() -> new IllegalStateException("예약의 묶음이 없습니다: " + reservationId));

        // ④ 예약을 잠그면서 DB에서 다시 읽음
        //    ①에서 읽은 객체를 JPA가 기억하고 있어서, 잠금 조회만으로는 상태가 갱신되지 않음
        //    (그 사이 다른 트랜잭션이 정산했다면 옛 상태로 이중 정산될 수 있음)
        entityManager.refresh(reservation, LockModeType.PESSIMISTIC_WRITE);

        // ⑤ 이미 정산된 예약이면 아무것도 바꾸지 않음 → 늦게 온 결과는 버림
        if (!reservation.isReserved()) {
            return false;
        }

        Instant now = Instant.now(clock);
        TokenLedgerKind kind;
        if (settlement == Settlement.CONFIRM) {
            wallet.confirmOne(now);
            lot.confirmOne(now);
            reservation.confirm(now);
            kind = TokenLedgerKind.CONFIRM;
        } else {
            wallet.returnOne(now);
            lot.returnOne(now);
            reservation.returnToWallet(now);
            kind = TokenLedgerKind.RETURN;
        }
        ledgerRepository.save(TokenLedger.forReservation(wallet.getId(), lot.getId(), reservation.getId(), kind, now));
        if (settlement == Settlement.CONFIRM) {
            lowBalanceNotifier.afterUse(wallet, reservation.getId()); // 토큰 부족·소진 알림 (#71)
        }
        return true;
    }
}
