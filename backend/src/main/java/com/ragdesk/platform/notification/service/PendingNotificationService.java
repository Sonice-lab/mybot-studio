package com.ragdesk.platform.notification.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

// NotificationService 구현 전 임시 빈 — #24 실제 구현으로 교체하며 이 파일은 삭제합니다
// 목적: 다른 모듈이 main 코드에서 NotificationService를 주입해도 애플리케이션이 기동되게 함
// 알림은 권한 검사가 아니므로 예외 대신 경고 로그만 남기고 넘어갑니다
// (예외를 던지면 #24 전까지 다른 담당자의 업무 API가 로컬 실행에서 모두 실패함)
// 테스트에서는 이 빈 대신 각자 src/test의 가짜 구현이나 @MockitoBean을 쓰세요
@Slf4j
@Service
class PendingNotificationService implements NotificationService {

    @Override
    public void recordOnce(Long memberId, String eventKey, NotificationType type,
                           NotificationTarget target, String summary) {
        log.warn("NotificationService 구현 전(#24): 알림을 저장하지 않음 type={}, eventKey={}", type, eventKey);
    }

    @Override
    public void recordOnceForActiveAdmins(String eventKey, NotificationType type,
                                          NotificationTarget target, String summary) {
        log.warn("NotificationService 구현 전(#24): 운영자 알림을 저장하지 않음 type={}, eventKey={}", type, eventKey);
    }

}
