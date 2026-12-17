package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.entity.QuoteStatus;
import com.ragdesk.platform.application.repository.QuoteRepository;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Slf4j
@Configuration
@EnableScheduling
@RequiredArgsConstructor
@ConditionalOnProperty(
    prefix = "app.quote.expiry-scheduler",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true
)
class QuoteExpiryScheduler {

    private final QuoteRepository quoteRepository;
    private final QuoteService quoteService;
    private final Clock clock;

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1M")
    void expireDueQuotes() {
        List<Long> candidates = quoteRepository.findExpiryCandidateIds(
            ProductionJobStatus.QUOTED,
            List.of(QuoteStatus.OFFERED, QuoteStatus.AGREED),
            clock.instant()
        );

        for (Long quoteId : candidates) {
            try {
                quoteService.expire(quoteId);
            } catch (RuntimeException exception) {
                log.error("견적 자동 만료 처리 실패. quoteId={}", quoteId, exception);
            }
        }
    }
}
