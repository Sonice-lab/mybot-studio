package com.ragdesk.platform.statistics.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.statistics.entity.QuestionOutcome.Outcome;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

// 방문자 질문 결과 기록 (#49): 요청당 1건, 트랜잭션 필수. Docker 필요
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class QuestionOutcomeServiceTest {

    @Autowired QuestionOutcomeService questionOutcomeService;
    @Autowired ChatbotService chatbotService;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    private TransactionTemplate transaction;
    private Long botId;
    private Long settingId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')",
                    "https://accounts.google.com", UUID.randomUUID().toString(), "outcome@example.com");
            jdbc.update("INSERT INTO workspaces (member_id) VALUES (LAST_INSERT_ID())");
            botId = chatbotService.createCandidateBot(jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class));
            jdbc.update("""
                    INSERT INTO bot_settings (bot_id, revision, bot_name, site_name, contact_text, welcome, color, retrieval_config)
                    VALUES (?, 1, '상담봇', '테스트 상점', '010-0000-0000', '안녕하세요', '#2563EB', '{}')
                    """, botId);
            settingId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        });
    }

    @Test
    void 결과를_한_건_기록하고_원문_없이_코드와_설정만_남긴다() {
        transaction.executeWithoutResult(status ->
                questionOutcomeService.recordOnce(botId, "key-1", Outcome.FALLBACK, null, settingId));

        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM question_outcomes WHERE bot_id = ?", botId);
        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("request_key", "key-1")
                    .containsEntry("outcome", "FALLBACK")
                    .containsEntry("setting_id", settingId);
            assertThat(row.get("finished_at")).isNotNull();
        });
        Boolean saved = transaction.execute(status -> questionOutcomeService.exists(botId, "key-1"));
        Boolean other = transaction.execute(status -> questionOutcomeService.exists(botId, "key-2"));
        assertThat(saved).isTrue();
        assertThat(other).isFalse();
    }

    @Test
    void 같은_요청을_다시_기록해도_처음_한_건만_남는다() {
        transaction.executeWithoutResult(status -> {
            questionOutcomeService.recordOnce(botId, "key-1", Outcome.ANSWERED, null, settingId);
            questionOutcomeService.recordOnce(botId, "key-1", Outcome.ERROR, null, null);
        });

        assertThat(jdbc.queryForList("SELECT outcome FROM question_outcomes WHERE bot_id = ?", String.class, botId))
                .containsExactly("ANSWERED");
    }

    @Test
    void 트랜잭션_밖에서_부르면_예외() {
        assertThatThrownBy(() -> questionOutcomeService.recordOnce(botId, "key-1", Outcome.ERROR, null, null))
                .isInstanceOf(IllegalTransactionStateException.class);
    }
}
