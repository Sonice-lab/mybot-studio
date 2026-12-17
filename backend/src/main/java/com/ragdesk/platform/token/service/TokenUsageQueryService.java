package com.ragdesk.platform.token.service;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.token.dto.TokenUsageView;
import com.ragdesk.platform.token.dto.TokenUsageView.DailyUsage;
import com.ragdesk.platform.token.repository.TokenWalletRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 일별 토큰 사용량 집계 (#71, F-TOK-006 · BR-STAT-02). 소유권 확인은 컨트롤러에서 먼저 끝낼 것
// 기준: KST 달력 날짜, 오늘 포함 최근 N일, 확정 차감 원장(CONFIRM)만. #72 통계에서도 재사용
@Service
public class TokenUsageQueryService {

    public static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final int MAX_DAYS = 30;

    private final TokenWalletRepository walletRepository;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public TokenUsageQueryService(TokenWalletRepository walletRepository, JdbcTemplate jdbc, Clock clock) {
        this.walletRepository = walletRepository;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    // 오늘 포함 최근 days일 (1~30). 지갑이 없으면(최초 승인 전) 모두 0
    @Transactional(readOnly = true)
    public TokenUsageView getDailyUsage(long botId, int days) {
        if (days < 1 || days > MAX_DAYS) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
        LocalDate today = LocalDate.now(clock.withZone(KST));
        LocalDate from = today.minusDays(days - 1L);

        Map<LocalDate, Long> usedByDay = walletRepository.findByBotId(botId)
            .map(wallet -> sumConfirmedByDay(wallet.getId(), from))
            .orElse(Map.of());

        // 사용이 없던 날도 0으로 채움 → 화면이 빈 날을 계산하지 않아도 됨
        List<DailyUsage> daily = from.datesUntil(today.plusDays(1))
            .map(date -> new DailyUsage(date, usedByDay.getOrDefault(date, 0L)))
            .toList();
        long total = daily.stream().mapToLong(DailyUsage::used).sum();
        return new TokenUsageView(from, today, total, daily);
    }

    // DB는 UTC로 저장 → 시작은 KST 자정을 UTC로 바꿔 조건에 쓰고, 날짜는 +9시간 해서 KST 날짜로 묶음
    // (한국은 서머타임이 없어 +9시간 고정). 확정 1건의 delta_reserved는 -1이라 부호를 바꿔 더함
    private Map<LocalDate, Long> sumConfirmedByDay(long walletId, LocalDate from) {
        LocalDateTime startUtc = from.atStartOfDay(KST).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        Map<LocalDate, Long> result = new HashMap<>();
        jdbc.query("""
                SELECT DATE(DATE_ADD(created_at, INTERVAL 9 HOUR)) AS usage_date, SUM(-delta_reserved) AS used
                FROM token_ledger
                WHERE wallet_id = ? AND kind = 'CONFIRM' AND created_at >= ?
                GROUP BY usage_date
                """,
            rs -> {
                result.put(rs.getObject("usage_date", LocalDate.class), rs.getLong("used"));
            },
            walletId, startUtc);
        return result;
    }
}
