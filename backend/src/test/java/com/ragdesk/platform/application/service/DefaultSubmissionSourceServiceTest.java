package com.ragdesk.platform.application.service;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class DefaultSubmissionSourceServiceTest {

    @Autowired
    private SubmissionSourceService submissionSourceService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ChatbotService chatbotService;

    @Test
    void 제출본_ID로_저장소_키를_조회한다() {
        String objectKey = "submissions/" + UUID.randomUUID() + "/guide.pdf";
        Long submissionId = insertSubmission(objectKey);

        assertThat(submissionSourceService.findObjectKey(submissionId))
            .isEqualTo(objectKey);
    }

    @Test
    void 제출본이_없으면_RESOURCE_NOT_FOUND를_던진다() {
        assertThatThrownBy(() -> submissionSourceService.findObjectKey(Long.MAX_VALUE))
            .isInstanceOfSatisfying(BusinessException.class, exception ->
                assertThat(exception.errorCode())
                    .isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    private Long insertSubmission(String objectKey) {
        jdbcTemplate.update("""
            INSERT INTO members (issuer, subject, email, role, status)
            VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')
            """,
            "https://accounts.google.com",
            UUID.randomUUID().toString(),
            "submission-source-" + UUID.randomUUID() + "@example.com");
        Long memberId = lastInsertedId();

        jdbcTemplate.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        Long workspaceId = lastInsertedId();
        Long botId = chatbotService.createCandidateBot(workspaceId);

        jdbcTemplate.update("""
            INSERT INTO support_rooms (workspace_id, bot_id, type, status, last_activity_at)
            VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))
            """, workspaceId, botId);
        Long roomId = lastInsertedId();

        jdbcTemplate.update("""
            INSERT INTO production_jobs (room_id, bot_id, kind, status)
            VALUES (?, ?, 'INITIAL', 'PAID')
            """, roomId, botId);
        Long jobId = lastInsertedId();

        jdbcTemplate.update("""
            INSERT INTO submissions (
                job_id, version, object_key, filename, size_bytes,
                page_count, sha256, site_name, contact_text, submitted_by
            )
            VALUES (?, 1, ?, 'guide.pdf', 1000, 1, ?, '테스트 사이트', '테스트 문의처', ?)
            """, jobId, objectKey, new byte[32], memberId);

        return lastInsertedId();
    }

    private Long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
