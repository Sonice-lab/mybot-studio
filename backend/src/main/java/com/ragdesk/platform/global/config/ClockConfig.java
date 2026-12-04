package com.ragdesk.platform.global.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// 서버 현재 시각 (UTC). 모든 모듈이 "지금"을 여기서 꺼냄 (컨벤션: 시간은 Clock 주입, DB UTC)
// Instant.now()를 직접 부르지 말고 Clock을 주입받아 clock.instant() 사용 → 테스트에서 시각을 고정할 수 있음
// 이 빈은 하나만: 다른 곳에 Clock 빈을 또 만들면 주입할 곳에서 기동 실패
@Configuration
public class ClockConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

}
