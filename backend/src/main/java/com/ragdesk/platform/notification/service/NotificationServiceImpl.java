package com.ragdesk.platform.notification.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.notification.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

// NotificationService 계약 구현 (#24)
// MANDATORY: 계약대로 부르는 쪽 트랜잭션 안에서만 동작. 밖에서 부르면 IllegalTransactionStateException
//            → 업무는 롤백됐는데 알림만 남는 실수를 개발 중에 바로 발견
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
class NotificationServiceImpl implements NotificationService {

    private final NotificationRepository notificationRepository;
    private final AccountService accountService;
    private final Clock clock;

    @Override
    public void recordOnce(Long memberId, String eventKey, NotificationType type,
                           NotificationTarget target, String summary) {
        insert(memberId, eventKey, type, target, summary, clock.instant());
    }

    @Override
    public void recordOnceForActiveAdmins(String eventKey, NotificationType type,
                                          NotificationTarget target, String summary) {
        List<Long> adminIds = accountService.findActiveAdminIds();
        if (adminIds.isEmpty()) {
            log.warn("활성 운영자가 없어 알림을 저장하지 않음: eventKey={}, type={}", eventKey, type);
            return;
        }
        Instant now = clock.instant();
        for (Long adminId : adminIds) {
            insert(adminId, eventKey, type, target, summary, now);
        }
    }

    private void insert(Long memberId, String eventKey, NotificationType type,
                        NotificationTarget target, String summary, Instant now) {
        notificationRepository.insertOnce(now, memberId, eventKey,
                type.name(), target.type().name(), target.id(), summary);
    }
}
