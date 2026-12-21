package com.ragdesk.platform.token;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;

// 토큰 테스트용 데이터 준비·정리 (다른 모듈 엔티티를 쓰지 않고 SQL로)
// 예약 행의 FK(묶음·챗봇·지식 버전·설정)를 채우려면 회원 → 워크스페이스 → 챗봇 → 상담방 → 제작 → 제출 → 지식 버전까지 필요
// 이름 충돌을 막으려고 만들 때마다 무작위 접미사를 붙임
public final class TokenTestFixture {

    public final long memberId;
    public final long workspaceId;
    public final long botId;
    public final long knowledgeVersionId;
    public final long settingId;

    private final JdbcTemplate jdbc;

    private TokenTestFixture(JdbcTemplate jdbc, long memberId, long workspaceId, long botId,
                             long knowledgeVersionId, long settingId) {
        this.jdbc = jdbc;
        this.memberId = memberId;
        this.workspaceId = workspaceId;
        this.botId = botId;
        this.knowledgeVersionId = knowledgeVersionId;
        this.settingId = settingId;
    }

    public static TokenTestFixture create(JdbcTemplate jdbc) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        jdbc.update("""
                INSERT INTO members (issuer, subject, email, role, status)
                VALUES ('test', ?, 'token-fixture@example.com', 'CLIENT', 'ACTIVE')
                """, "token-fixture-" + suffix);
        long memberId = lastId(jdbc);
        jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        long workspaceId = lastId(jdbc);
        jdbc.update("INSERT INTO bots (workspace_id, public_id, lifecycle) VALUES (?, ?, 'ISSUED')",
            workspaceId, "token-fixture-" + suffix);
        long botId = lastId(jdbc);

        jdbc.update("""
                INSERT INTO support_rooms (workspace_id, bot_id, type, status, last_activity_at)
                VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))
                """, workspaceId, botId);
        long roomId = lastId(jdbc);
        jdbc.update("INSERT INTO production_jobs (room_id, bot_id, kind, status) VALUES (?, ?, 'INITIAL', 'COMPLETED')",
            roomId, botId);
        long jobId = lastId(jdbc);
        jdbc.update("""
                INSERT INTO submissions (job_id, version, object_key, filename, size_bytes, page_count,
                                         sha256, site_name, contact_text, submitted_by)
                VALUES (?, 1, ?, 'guide.pdf', 1000, 3, ?, '테스트 상점', '010-0000-0000', ?)
                """, jobId, "token-fixture/" + suffix, new byte[32], memberId);
        long submissionId = lastId(jdbc);
        jdbc.update("""
                INSERT INTO knowledge_versions (bot_id, submission_id, version, status, embedding_model, dimension,
                                                chunk_config)
                VALUES (?, ?, 1, 'READY', 'test-embedding', 1024, JSON_OBJECT())
                """, botId, submissionId);
        long knowledgeVersionId = lastId(jdbc);
        jdbc.update("""
                INSERT INTO bot_settings (bot_id, revision, bot_name, site_name, welcome, color, retrieval_config,
                                          contact_text)
                VALUES (?, 1, '테스트 챗봇', '테스트 상점', '안녕하세요', '#000000', JSON_OBJECT(), '010-0000-0000')
                """, botId);
        long settingId = lastId(jdbc);

        return new TokenTestFixture(jdbc, memberId, workspaceId, botId, knowledgeVersionId, settingId);
    }

    // 충전 결제 1건 (token_lots.payment_id FK용). 결제 모듈 엔티티를 쓰지 않고 SQL로
    public long createPayment(String pgPaymentId) {
        jdbc.update("""
                INSERT INTO payment_orders
                    (bot_id, kind, amount, pg_payment_id, status, expires_at, token_quantity, product_name)
                VALUES (?, 'TOKEN', 5000, ?, 'PAID', CURRENT_TIMESTAMP(6), 50, '테스트 토큰 50개')
                """, botId, pgPaymentId);
        long orderId = lastId(jdbc);
        jdbc.update("INSERT INTO payments (order_id, amount, paid_at, status) VALUES (?, 5000, CURRENT_TIMESTAMP(6), 'PAID')",
            orderId);
        return lastId(jdbc);
    }

    // FK 역순으로 이 챗봇에 딸린 행을 모두 삭제 (자식 → 부모)
    public void delete() {
        jdbc.update("DELETE l FROM token_ledger l JOIN token_wallets w ON l.wallet_id = w.id WHERE w.bot_id = ?", botId);
        jdbc.update("DELETE FROM token_reservations WHERE bot_id = ?", botId);
        jdbc.update("DELETE t FROM token_lots t JOIN token_wallets w ON t.wallet_id = w.id WHERE w.bot_id = ?", botId);
        jdbc.update("DELETE FROM token_wallets WHERE bot_id = ?", botId);
        // 묶음(payment_id)이 결제를 가리키므로 묶음 뒤, 주문(bot_id)이 챗봇을 가리키므로 챗봇 앞
        jdbc.update("DELETE p FROM payments p JOIN payment_orders o ON p.order_id = o.id WHERE o.bot_id = ?", botId);
        jdbc.update("DELETE FROM payment_orders WHERE bot_id = ?", botId);
        jdbc.update("DELETE FROM knowledge_versions WHERE bot_id = ?", botId);
        jdbc.update("DELETE s FROM submissions s JOIN production_jobs j ON s.job_id = j.id WHERE j.bot_id = ?", botId);
        jdbc.update("DELETE FROM production_jobs WHERE bot_id = ?", botId);
        jdbc.update("DELETE FROM support_rooms WHERE bot_id = ?", botId);
        jdbc.update("DELETE FROM bot_settings WHERE bot_id = ?", botId);
        jdbc.update("DELETE FROM bots WHERE id = ?", botId);
        jdbc.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
        jdbc.update("DELETE FROM notifications WHERE member_id = ?", memberId); // #71 토큰 부족 알림
        jdbc.update("DELETE FROM members WHERE id = ?", memberId);
    }

    private static long lastId(JdbcTemplate jdbc) {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
