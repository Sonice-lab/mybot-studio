package com.ragdesk.platform.token.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import com.ragdesk.platform.token.entity.TokenWallet;
import com.ragdesk.platform.token.repository.TokenLotRepository;
import org.springframework.stereotype.Component;

// 토큰 부족 알림 (#71, BR-TOK-04): 10개 이하 진입·0개 도달 각각 한 번, 충전으로 기준을 넘으면 다시 알림
// 잔액 = 고객이 실제로 쓸 수 있는 수량 (지갑 화면과 같음: 환불 잠금 묶음 제외)
// 호출자가 챗봇·지갑을 잠근 트랜잭션 안에서 부름 → 차감·충전과 알림이 함께 커밋
@Component
class LowBalanceNotifier {

    static final long LOW_THRESHOLD = 10;

    private final TokenLotRepository lotRepository;
    private final ChatbotService chatbotService;
    private final AccountService accountService;
    private final NotificationService notificationService;

    LowBalanceNotifier(TokenLotRepository lotRepository, ChatbotService chatbotService,
                       AccountService accountService, NotificationService notificationService) {
        this.lotRepository = lotRepository;
        this.chatbotService = chatbotService;
        this.accountService = accountService;
        this.notificationService = notificationService;
    }

    // 사용 확정 직후. 알림 키는 확정한 예약 ID로 (충전 후 다시 알릴 때 키가 겹치지 않게)
    void afterUse(TokenWallet wallet, long reservationId) {
        if (wallet.isLowNotified() && wallet.isZeroNotified()) {
            return; // 둘 다 이미 보냄 → 잔액 계산도 하지 않음
        }
        long usable = usable(wallet);
        if (usable == 0 && wallet.markZeroNotified()) {
            wallet.markLowNotified(); // 0이면 10개 이하 알림은 따로 보내지 않음
            notifyOwner(wallet.getBotId(), NotificationType.TOKEN_EMPTY, "TOKEN_EMPTY:reservation:" + reservationId,
                "챗봇 토큰을 모두 사용했습니다. 충전하기 전까지 방문자 질문에 답변하지 않습니다.");
        } else if (usable > 0 && usable <= LOW_THRESHOLD && wallet.markLowNotified()) {
            notifyOwner(wallet.getBotId(), NotificationType.TOKEN_LOW, "TOKEN_LOW:reservation:" + reservationId,
                "챗봇 토큰이 " + usable + "개 남았습니다. 미리 충전하면 답변이 멈추지 않습니다.");
        }
    }

    // 충전 직후: 기준을 넘었으면 다시 알릴 수 있게
    void afterCharge(TokenWallet wallet) {
        if (!wallet.isLowNotified() && !wallet.isZeroNotified()) {
            return;
        }
        wallet.resetAlerts(usable(wallet), LOW_THRESHOLD);
    }

    private long usable(TokenWallet wallet) {
        long locked = lotRepository.sumAvailableByKind(wallet.getId()).stream()
            .filter(balance -> Boolean.TRUE.equals(balance.refundLocked()))
            .mapToLong(balance -> balance.available() == null ? 0 : balance.available())
            .sum();
        return wallet.getAvailable() - locked;
    }

    private void notifyOwner(long botId, NotificationType type, String eventKey, String message) {
        Long ownerId = accountService.requireWorkspaceOwnerId(chatbotService.findWorkspaceId(botId));
        notificationService.recordOnce(ownerId, eventKey, type,
            new NotificationTarget(NotificationTargetType.BOT, botId), message);
    }
}
