package com.ragdesk.platform.token.config;

import com.ragdesk.platform.token.service.ExpiredReservationRecovery;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

// 만료 예약 회수 스케줄 (#29): 서버 켤 때 한 번(initialDelay = 0) + 이전 실행이 끝나고 1분마다
// app.token.recovery.enabled=false면 스케줄을 켜지 않음 (테스트 프로필: 회수 로직은 테스트가 직접 호출)
// 단일 인스턴스 전제. 여러 대로 늘리면 실행 중복 방지(분산 잠금)가 필요
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "app.token.recovery", name = "enabled", havingValue = "true", matchIfMissing = true)
class TokenRecoverySchedulingConfig {

    private final ExpiredReservationRecovery recovery;

    TokenRecoverySchedulingConfig(ExpiredReservationRecovery recovery) {
        this.recovery = recovery;
    }

    @Scheduled(initialDelayString = "PT0S", fixedDelayString = "PT1M")
    void recoverExpiredReservations() {
        recovery.recoverExpired();
    }
}
