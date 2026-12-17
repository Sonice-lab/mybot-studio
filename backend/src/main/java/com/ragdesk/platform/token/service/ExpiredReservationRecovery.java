package com.ragdesk.platform.token.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.token.entity.TokenReservation;
import com.ragdesk.platform.token.entity.TokenReservationStatus;
import com.ragdesk.platform.token.repository.TokenReservationRepository;
import com.ragdesk.platform.token.service.TokenReservationService.Settlement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

// 만료 예약 단순 회수 (#29, F-TOK-004). 1차: 만료된 RESERVED를 반환
// 1건마다: 새 트랜잭션 → lockBot → settle(RETURN)  (#49와 같은 잠금 순서·같은 코드)
// 늦은 답변과 경쟁하면 챗봇 잠금 아래에서 먼저 온 쪽만 성공하고, 나중 쪽은 settle이 false (동시 실행 테스트: ExpiredReservationRecoveryTest, #67)
@Component
public class ExpiredReservationRecovery {

    private static final Logger log = LoggerFactory.getLogger(ExpiredReservationRecovery.class);

    // 한 번 실행에 최대 회수 건수 (나머지는 다음 실행에서)
    static final int BATCH_SIZE = 100;

    private final TokenReservationRepository reservationRepository;
    private final TokenReservationService reservationService;
    private final ChatbotService chatbotService;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ExpiredReservationRecovery(TokenReservationRepository reservationRepository,
                                      TokenReservationService reservationService, ChatbotService chatbotService,
                                      TransactionTemplate tx, Clock clock) {
        this.reservationRepository = reservationRepository;
        this.reservationService = reservationService;
        this.chatbotService = chatbotService;
        this.tx = tx;
        this.clock = clock;
    }

    // 회수한 건수를 돌려줌 (이미 정산된 건은 세지 않음)
    public int recoverExpired() {
        List<TokenReservation> expired = reservationRepository
            .findByStatusAndExpiresAtLessThanEqualOrderByExpiresAtAsc(
                TokenReservationStatus.RESERVED, Instant.now(clock), Limit.of(BATCH_SIZE));

        int recovered = 0;
        for (TokenReservation reservation : expired) {
            try {
                Boolean returned = tx.execute(status -> {
                    chatbotService.lockBot(reservation.getBotId());
                    return reservationService.settle(reservation.getId(), Settlement.RETURN);
                });
                if (Boolean.TRUE.equals(returned)) {
                    recovered++;
                }
            } catch (RuntimeException exception) {
                // 한 건 실패로 나머지를 멈추지 않음. 다음 실행에서 다시 시도
                log.warn("만료 예약 회수 실패: reservation {}", reservation.getId(), exception);
            }
        }
        if (recovered > 0) {
            log.info("만료 예약 {}건 회수", recovered);
        }
        return recovered;
    }
}
