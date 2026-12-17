package com.ragdesk.platform.payment;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

// 환불 테스트용 제작 결제 1건 (결제 모듈 엔티티를 쓰지 않고 SQL로)
// TokenTestFixture가 만든 챗봇의 제작 작업(INITIAL·COMPLETED)에 결제를 연결 (paid_payment_id)
public final class ProductionPaymentFixture {

    private ProductionPaymentFixture() {
    }

    public static long create(JdbcTemplate jdbc, long botId, long amount) {
        jdbc.update("""
                INSERT INTO payment_orders (bot_id, kind, amount, pg_payment_id, status, expires_at, product_name)
                VALUES (?, 'PRODUCTION', ?, ?, 'PAID', CURRENT_TIMESTAMP(6), '챗봇 제작')
                """, botId, amount, "pay-refund-test-" + UUID.randomUUID());
        long orderId = lastId(jdbc);
        jdbc.update("""
                INSERT INTO payments (order_id, amount, paid_at, status)
                VALUES (?, ?, CURRENT_TIMESTAMP(6), 'PAID')
                """, orderId, amount);
        long paymentId = lastId(jdbc);
        jdbc.update("UPDATE production_jobs SET paid_payment_id = ? WHERE bot_id = ?", paymentId, botId);
        return paymentId;
    }

    private static long lastId(JdbcTemplate jdbc) {
        Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        if (id == null) {
            throw new IllegalStateException("LAST_INSERT_ID 없음");
        }
        return id;
    }
}
