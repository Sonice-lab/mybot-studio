package com.ragdesk.platform.payment.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ProductionPaymentQueryService {

    private final JdbcTemplate jdbcTemplate;

    // 호출자가 같은 트랜잭션에서 제작 작업 행의 쓰기 잠금을 획득한 뒤 호출한다.
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean hasUnresolvedOrder(Long jobId) {
        Boolean exists = jdbcTemplate.queryForObject("""
            SELECT EXISTS (
                SELECT 1
                FROM quotes quote
                JOIN payment_orders payment_order
                    ON payment_order.quote_id = quote.id
                WHERE quote.job_id = ?
                  AND (
                      payment_order.pending_slot = 1
                      OR payment_order.status IN ('CREATED', 'PENDING', 'UNKNOWN')
                  )
            )
            """, Boolean.class, jobId);

        return Boolean.TRUE.equals(exists);
    }
}
